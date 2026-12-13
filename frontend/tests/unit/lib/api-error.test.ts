import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, failureKind, fetchJson } from "@/lib/api-error";

/**
 * Fallos de las peticiones del navegador al proxy (005, FR-014, SC-002): "saturado" solo con el estado
 * 503 y el cuerpo `{"code":"SERVICE_BUSY"}`; todo lo demás es un fallo corriente.
 */
describe("failureKind", () => {
  it("es busy solo con 503 y SERVICE_BUSY (005, FR-014)", () => {
    expect(failureKind(new ApiError(503, "SERVICE_BUSY"))).toBe("busy");
  });

  it("cualquier otro estado o código es failure, aunque lleve SERVICE_BUSY (005, SC-002)", () => {
    expect(failureKind(new ApiError(502, "SERVICE_BUSY"))).toBe("failure");
    expect(failureKind(new ApiError(504, "SERVICE_BUSY"))).toBe("failure");
    expect(failureKind(new ApiError(429, "SERVICE_BUSY"))).toBe("failure");
    expect(failureKind(new ApiError(503, "PROVIDER_UNAVAILABLE"))).toBe("failure");
    expect(failureKind(new ApiError(503, "service_busy"))).toBe("failure");
    expect(failureKind(new ApiError(503))).toBe("failure");
    expect(failureKind(new ApiError(502, "PROVIDER_UNAVAILABLE"))).toBe("failure");
  });

  it("lo que no es un ApiError es failure: red caída, JSON ilegible, cualquier valor (005, SC-002)", () => {
    expect(failureKind(new TypeError("Failed to fetch"))).toBe("failure");
    expect(failureKind(new SyntaxError("Unexpected token"))).toBe("failure");
    expect(failureKind(new Error("SERVICE_BUSY"))).toBe("failure");
    expect(failureKind({ status: 503, code: "SERVICE_BUSY" })).toBe("failure");
    expect(failureKind(undefined)).toBe("failure");
    expect(failureKind(null)).toBe("failure");
    expect(failureKind("SERVICE_BUSY")).toBe("failure");
  });
});

describe("fetchJson", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  const json = (status: number, body: string, contentType = "application/json") =>
    new Response(body, { status, headers: { "content-type": contentType } });

  async function failureOf(response: Response): Promise<unknown> {
    fetchMock.mockResolvedValueOnce(response);
    return fetchJson("/api/cities?query=cor").then(
      () => undefined,
      (error: unknown) => error,
    );
  }

  it("devuelve el cuerpo JSON de una respuesta correcta y pasa la petición tal cual", async () => {
    fetchMock.mockResolvedValueOnce(json(200, '{"items":[],"hasMore":false}'));
    const controller = new AbortController();
    const init = { method: "POST", body: "{}", signal: controller.signal };

    const result = await fetchJson<{ hasMore: boolean }>("/api/nearest-city", init);

    expect(result).toEqual({ items: [], hasMore: false });
    expect(fetchMock).toHaveBeenCalledWith("/api/nearest-city", init);
  });

  it("una respuesta 503 con SERVICE_BUSY lanza un ApiError con su estado y su código (005, FR-014)", async () => {
    const error = await failureOf(json(503, '{"code":"SERVICE_BUSY"}'));

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 503, code: "SERVICE_BUSY" });
    expect(failureKind(error)).toBe("busy");
  });

  it("los demás fallos conservan su estado y su código, y no son saturación (005, SC-002)", async () => {
    const cases: [number, string, string | undefined][] = [
      [502, '{"code":"PROVIDER_UNAVAILABLE"}', "PROVIDER_UNAVAILABLE"],
      [504, '{"code":"PROVIDER_TIMEOUT"}', "PROVIDER_TIMEOUT"],
      [404, '{"code":"NO_CITY_FOUND"}', "NO_CITY_FOUND"],
      [503, '{"code":"PROVIDER_UNAVAILABLE"}', "PROVIDER_UNAVAILABLE"],
      [502, '{"code":"SERVICE_BUSY"}', "SERVICE_BUSY"],
    ];
    for (const [status, body, code] of cases) {
      const error = await failureOf(json(status, body));
      expect(error).toBeInstanceOf(ApiError);
      expect(error).toMatchObject({ status, code });
      expect(failureKind(error)).toBe("failure");
    }
  });

  it("un cuerpo que no es JSON, vacío o sin código da un ApiError sin código (005, SC-002)", async () => {
    for (const response of [
      json(503, "Service Unavailable", "text/plain"),
      json(503, ""),
      json(503, "null"),
      json(503, "[]"),
      json(503, '{"code":503}'),
      json(503, "{}"),
    ]) {
      const error = await failureOf(response);
      expect(error).toBeInstanceOf(ApiError);
      expect(error).toMatchObject({ status: 503 });
      expect((error as ApiError).code).toBeUndefined();
      expect(failureKind(error)).toBe("failure");
    }
  });

  it("el error no lleva el cuerpo ni la dirección en su mensaje (privacidad)", async () => {
    fetchMock.mockResolvedValueOnce(json(502, '{"code":"PROVIDER_UNAVAILABLE","detail":"cordoba"}'));

    const error = await fetchJson("/api/cities?query=cordoba").catch((e: unknown) => e);

    expect((error as ApiError).message).not.toContain("cordoba");
    expect((error as ApiError).message).not.toContain("detail");
  });

  it("un fallo de red o un JSON ilegible en una respuesta correcta se propagan y son failure", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    const network = await fetchJson("/api/cities?query=cor").catch((e: unknown) => e);
    fetchMock.mockResolvedValueOnce(json(200, "no es JSON"));
    const unreadable = await fetchJson("/api/cities?query=cor").catch((e: unknown) => e);

    expect(network).toBeInstanceOf(TypeError);
    expect(failureKind(network)).toBe("failure");
    expect(unreadable).not.toBeInstanceOf(ApiError);
    expect(failureKind(unreadable)).toBe("failure");
  });

  it("una petición abortada rechaza con el motivo del aborto, no con un ApiError", async () => {
    const abort = new DOMException("aborted", "AbortError");
    fetchMock.mockRejectedValueOnce(abort);

    await expect(fetchJson("/api/cities?query=cor")).rejects.toBe(abort);
  });
});
