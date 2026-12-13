// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { POST } from "@/app/api/nearest-city/route";
import type { components } from "@/lib/api-types";

describe("POST /api/nearest-city", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation(() => undefined);
    fetchMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  function request(body: string): Request {
    return new Request("http://localhost:3000/api/nearest-city", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body,
    });
  }

  it("reenvía la ubicación al backend por POST, en el cuerpo y no en la URL", async () => {
    const answer = '{"city":{"id":3860259,"name":"Córdoba","latitude":-31.40648,"longitude":-64.18853},"distance":1.7}';
    fetchMock.mockResolvedValue(new Response(answer, { status: 200, headers: { "content-type": "application/json" } }));

    const response = await POST(request('{"latitude":-31.42,"longitude":-64.18}'));

    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(String(url)).toBe("http://backend.internal:8080/api/v1/nearest-city");
    expect(init?.method).toBe("POST");
    expect(JSON.parse(String(init?.body))).toEqual({ latitude: -31.42, longitude: -64.18 });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(JSON.parse(answer));
  });

  it("reenvía los errores del backend tal cual", async () => {
    fetchMock.mockResolvedValue(
      new Response('{"code":"NO_CITY_FOUND"}', { status: 404, headers: { "content-type": "application/json" } }),
    );

    const response = await POST(request('{"latitude":-45,"longitude":-50}'));

    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({ code: "NO_CITY_FOUND" });
  });

  it("un cuerpo que no es JSON responde 400 INVALID_REQUEST sin llamar al backend", async () => {
    const response = await POST(request("no es json"));

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ code: "INVALID_REQUEST" });
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

/**
 * Contenido acotado (005, US2): la única operación que acepta contenido lo limita a 1024 bytes, lo
 * rechaza sin esperar a recibirlo (413) y solo admite JSON (415). Orden: tipo, tamaño declarado,
 * lectura acotada y, al final, el 400 de siempre (FR-080). Nada llega al backend (FR-026).
 */
describe("POST /api/nearest-city: contenido acotado (005, US2)", () => {
  const fetchMock = vi.fn<typeof fetch>();
  const LOCATION = '{"latitude":-31.42,"longitude":-64.18}';
  const LIMIT = 1024;
  const MIB = 1024 * 1024;
  const invalidRequest = { code: "INVALID_REQUEST" } satisfies components["schemas"]["Error"];

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation(() => undefined);
    fetchMock.mockReset();
    fetchMock.mockImplementation(
      async () =>
        new Response('{"city":{"id":1,"name":"X","latitude":0,"longitude":0},"distance":1.7}', {
          status: 200,
          headers: { "content-type": "application/json" },
        }),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  /** Un JSON válido seguido de espacios hasta ocupar exactamente `size` bytes. */
  function padded(size: number): string {
    return LOCATION + " ".repeat(size - LOCATION.length);
  }

  function post(body: BodyInit, headers: Record<string, string>): Request {
    return new Request("http://localhost:3000/api/nearest-city", { method: "POST", headers, body });
  }

  const json = { "content-type": "application/json" };

  interface Offer {
    /** Bytes que el lector llegó a pedir al emisor. */
    pulled: number;
    cancelled: boolean;
  }

  /**
   * Un contenido de `total` bytes que se genera a medida que se lee, en trozos de 64 KiB, sin
   * reservarlo en memoria: una ubicación válida y espacios hasta completar el tamaño, así que solo
   * el tamaño puede motivar un rechazo. Anota cuánto se pidió y si el lector lo canceló.
   */
  function offered(total: number, offer: Offer): ReadableStream<Uint8Array> {
    const first = new Uint8Array(64 * 1024).fill(32);
    first.set(new TextEncoder().encode(LOCATION));
    const blank = new Uint8Array(64 * 1024).fill(32);
    return new ReadableStream<Uint8Array>({
      pull(controller) {
        if (offer.pulled >= total) return controller.close();
        const piece = offer.pulled === 0 ? first : blank;
        const size = Math.min(piece.length, total - offer.pulled);
        offer.pulled += size;
        controller.enqueue(piece.subarray(0, size));
      },
      cancel() {
        offer.cancelled = true;
      },
    });
  }

  /** Un contenido que nunca llega: leerlo no termina. */
  function neverArrives(): ReadableStream<Uint8Array> {
    return new ReadableStream<Uint8Array>({ pull: () => new Promise<void>(() => undefined) });
  }

  function streamed(body: ReadableStream<Uint8Array>, headers: Record<string, string>): Request {
    // Node exige `duplex` para enviar un flujo; el tipo del DOM no lo declara.
    const init: RequestInit & { duplex: "half" } = { method: "POST", headers, body, duplex: "half" };
    return new Request("http://localhost:3000/api/nearest-city", init);
  }

  /** La respuesta de `POST`, o "tarde" si no llega en `ms`: una ruta que espera el contenido no termina. */
  async function answered(request: Request, ms = 1000): Promise<Response | "tarde"> {
    let timer: NodeJS.Timeout | undefined;
    const late = new Promise<"tarde">((resolve) => {
      timer = setTimeout(() => resolve("tarde"), ms);
    });
    try {
      return await Promise.race([POST(request), late]);
    } finally {
      clearTimeout(timer);
    }
  }

  async function expectRejection(response: Response | "tarde", status: 413 | 415) {
    expect(response, "la respuesta llegó sin esperar el contenido").not.toBe("tarde");
    const rejected = response as Response;
    expect(rejected.status).toBe(status);
    expect(rejected.headers.get("content-type")).toContain("application/json");
    expect(await rejected.json()).toEqual(invalidRequest);
    expect(fetchMock, "ninguna llamada al backend").not.toHaveBeenCalled();
  }

  // ---- En el límite: 1024 bytes se aceptan (FR-020) ----

  it("acepta 1024 bytes sin tamaño declarado y reenvía la ubicación (005, FR-020)", async () => {
    const response = await POST(post(padded(LIMIT), json));

    expect(response.status).toBe(200);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(JSON.parse(String(fetchMock.mock.calls[0]?.[1]?.body))).toEqual({ latitude: -31.42, longitude: -64.18 });
  });

  it("acepta 1024 bytes con el tamaño declarado (005, FR-020)", async () => {
    const response = await POST(post(padded(LIMIT), { ...json, "content-length": String(LIMIT) }));

    expect(response.status).toBe(200);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("acepta 1024 bytes que llegan por partes, sin tamaño declarado (005, FR-020)", async () => {
    const offer: Offer = { pulled: 0, cancelled: false };

    const response = await POST(streamed(offered(LIMIT, offer), json));

    expect(response.status).toBe(200);
    expect(offer.cancelled).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  // ---- Por encima del límite: 413 sin esperar el contenido (FR-020, FR-021) ----

  it("rechaza con 413 1025 bytes sin tamaño declarado (005, FR-020, FR-021, FR-026)", async () => {
    await expectRejection(await answered(post(padded(LIMIT + 1), json)), 413);
  });

  it("rechaza con 413 1025 bytes que llegan por partes (005, FR-020, FR-021, FR-026)", async () => {
    const offer: Offer = { pulled: 0, cancelled: false };

    await expectRejection(await answered(streamed(offered(LIMIT + 1, offer), json)), 413);
  });

  it.each([1025, 2048, 314_572_800])(
    "con %i bytes declarados y nada enviado, responde 413 sin esperar el contenido ni leerlo (005, FR-020, FR-021, FR-026)",
    async (declared) => {
      const request = streamed(neverArrives(), { ...json, "content-length": String(declared) });

      await expectRejection(await answered(request), 413);
      expect(request.bodyUsed, "el cuerpo no se leyó").toBe(false);
    },
  );

  it("ofrecidos 300 MB por partes, responde 413, cancela la lectura y lee una parte mínima (005, FR-021, SC-005)", async () => {
    const offer: Offer = { pulled: 0, cancelled: false };

    const response = await answered(streamed(offered(300 * MIB, offer), json), 5000);

    await expectRejection(response, 413);
    expect(offer.cancelled, "la lectura se canceló al pasar del límite").toBe(true);
    expect(offer.pulled, "bytes pedidos al emisor de 300 MB").toBeLessThan(MIB);
  });

  it("413 prevalece sobre 400: un contenido grande que no es JSON se rechaza por tamaño (005, FR-020, FR-080)", async () => {
    await expectRejection(await answered(post("no es json ".repeat(200), json)), 413);
  });

  // ---- Tipo de contenido (FR-022) ----

  it.each([
    "text/plain",
    "application/x-www-form-urlencoded",
    "application/xml",
    "multipart/form-data; boundary=x",
    "application/jsonp",
    "text/json",
  ])("rechaza con 415 el tipo %s (005, FR-022, FR-026, FR-028)", async (contentType) => {
    const request = post(LOCATION, { "content-type": contentType });

    await expectRejection(await answered(request), 415);
    expect(request.bodyUsed, "el cuerpo no se leyó").toBe(false);
  });

  it("rechaza con 415 un contenido sin tipo declarado (005, FR-022, FR-026, FR-028)", async () => {
    const bytes = new TextEncoder().encode(LOCATION);
    const request = post(bytes, {});
    expect(request.headers.get("content-type"), "la prueba no declara ningún tipo").toBeNull();

    await expectRejection(await answered(request), 415);
  });

  it.each(["application/json; charset=utf-8", "application/json;charset=UTF-8", "application/json; charset=ISO-8859-1"])(
    "acepta application/json con juego de caracteres declarado: %s (005, FR-022)",
    async (contentType) => {
      const response = await POST(post(LOCATION, { "content-type": contentType }));

      expect(response.status).toBe(200);
      expect(fetchMock).toHaveBeenCalledTimes(1);
    },
  );

  it("415 prevalece sobre 413: otro tipo con 1025 bytes declarados y nada enviado responde 415 sin esperar (005, FR-022, FR-080)", async () => {
    const request = streamed(neverArrives(), { "content-type": "text/plain", "content-length": String(LIMIT + 1) });

    await expectRejection(await answered(request), 415);
    expect(request.bodyUsed).toBe(false);
  });

  it("415 prevalece sobre 413: otro tipo con 300 MB por partes responde 415 y no los lee (005, FR-022, FR-080, SC-005)", async () => {
    const offer: Offer = { pulled: 0, cancelled: false };

    const response = await answered(streamed(offered(300 * MIB, offer), { "content-type": "text/plain" }), 5000);

    await expectRejection(response, 415);
    expect(offer.pulled, "bytes pedidos al emisor de 300 MB").toBeLessThan(MIB);
  });
});
