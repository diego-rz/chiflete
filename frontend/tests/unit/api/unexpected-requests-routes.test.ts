// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import * as cities from "@/app/api/cities/route";
import * as currentWeather from "@/app/api/current-weather/route";
import * as notFoundRoute from "@/app/api/[[...path]]/route";
import * as dailyForecast from "@/app/api/daily-forecast/route";
import * as nearestCity from "@/app/api/nearest-city/route";
import type { components } from "@/lib/api-types";
import { BAD_QUERY, GUARD_HEADER } from "@/lib/request-guard";

/**
 * Peticiones no previstas en las rutas de la API (005, US3): los parámetros se reenvían como texto, la
 * codificación y la forma del contenido se rechazan sin llamar al backend, y los métodos que no se
 * admiten responden 405 con su `Allow`. Con el servidor real lo comprueba `unexpected-requests.spec.ts`.
 */

// `connection()` solo existe dentro de una petición de Next.js; aquí basta con que se espere.
vi.mock("next/server", () => ({ connection: async () => undefined }));

const invalidRequest = { code: "INVALID_REQUEST" } satisfies components["schemas"]["Error"];
const BASE = "http://localhost:3000";

describe("rutas de la API: peticiones no previstas (005, US3)", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation(() => undefined);
    fetchMock.mockReset();
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  /** La consulta que recibió el backend, decodificada. */
  function forwarded(): URLSearchParams {
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const url = new URL(String(fetchMock.mock.calls[0]?.[0]));
    return url.searchParams;
  }

  const readRoutes = [
    { name: "cities", module: cities, path: "/api/cities", query: "query=cordoba" },
    { name: "current-weather", module: currentWeather, path: "/api/current-weather", query: "latitude=1&longitude=2" },
    { name: "daily-forecast", module: dailyForecast, path: "/api/daily-forecast", query: "latitude=1&longitude=2" },
  ] as const;

  describe.each(readRoutes)("GET $path", ({ module, path, query }) => {
    it("una consulta marcada como mal codificada responde 400 sin llamar al backend (FR-079, FR-026)", async () => {
      const response = await module.GET(
        new Request(`${BASE}${path}?${query}&x=%ZZ`, { headers: { [GUARD_HEADER]: BAD_QUERY } }),
      );

      expect(response.status).toBe(400);
      expect(response.headers.get("content-type")).toContain("application/json");
      expect(await response.json()).toEqual(invalidRequest);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it.each(["", "1", "ok", "valid", "invalid-encoding", "x".repeat(300)])(
      "otro valor de la cabecera interna (%j) no tiene efecto: la petición se atiende (FR-079)",
      async (value) => {
        const response = await module.GET(new Request(`${BASE}${path}?${query}`, { headers: { [GUARD_HEADER]: value } }));

        expect(response.status).toBe(200);
        expect(fetchMock).toHaveBeenCalledTimes(1);
      },
    );

    it.each(["POST", "PUT", "PATCH", "DELETE"] as const)("%s responde 405 con el Allow real y sin llamar al backend (FR-027, FR-028)", async (method) => {
      const handler = (module as unknown as Record<string, (request: Request) => Promise<Response> | Response>)[method];
      expect(handler, `la ruta exporta ${method}`).toBeTypeOf("function");

      const response = await (handler as (request: Request) => Promise<Response> | Response)(
        new Request(`${BASE}${path}?${query}`, { method }),
      );

      expect(response.status).toBe(405);
      expect(response.headers.get("allow")).toBe("GET, HEAD, OPTIONS");
      expect(await response.json()).toEqual(invalidRequest);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it("OPTIONS responde 204 sin cuerpo, con el Allow real y sin llamar al backend (FR-027)", async () => {
      const response = await module.OPTIONS();

      expect(response.status).toBe(204);
      expect(response.headers.get("allow")).toBe("GET, HEAD, OPTIONS");
      expect(await response.text()).toBe("");
      expect(fetchMock).not.toHaveBeenCalled();
    });
  });

  describe("GET /api/cities: los parámetros se reenvían como texto (FR-024)", () => {
    it.each(["", "-1", "100", "1.5", "abc", "1e1", "99999999999999999999", " 1", "+1", "0", "99"])(
      "offset=%j llega al backend sin convertir ni normalizar",
      async (offset) => {
        const encoded = encodeURIComponent(offset);

        await cities.GET(new Request(`${BASE}/api/cities?query=cordoba&offset=${encoded}`));

        const params = forwarded();
        expect(params.get("offset")).toBe(offset);
        expect(params.get("query")).toBe("cordoba");
        expect(params.get("limit")).toBe("5");
      },
    );

    it("sin offset, el backend recibe 0, que es lo que vale si se omite", async () => {
      await cities.GET(new Request(`${BASE}/api/cities?query=cordoba`));

      expect(forwarded().get("offset")).toBe("0");
    });

    it("sin texto, el backend lo recibe ausente", async () => {
      await cities.GET(new Request(`${BASE}/api/cities`));

      expect(forwarded().has("query")).toBe(false);
    });

    it("la cantidad es siempre la de la interfaz, no la que pida el cliente", async () => {
      await cities.GET(new Request(`${BASE}/api/cities?query=cordoba&limit=20&x=1`));

      const params = forwarded();
      expect(params.get("limit")).toBe("5");
      expect(params.has("x"), "los parámetros desconocidos no se reenvían").toBe(false);
    });
  });

  describe.each([
    { name: "current-weather", module: currentWeather, path: "/api/current-weather" },
    { name: "daily-forecast", module: dailyForecast, path: "/api/daily-forecast" },
  ])("GET $path: las coordenadas se reenvían como texto (FR-023)", ({ module, path }) => {
    it.each(["", "1e1", "1E+1", "0x1F", ".5", "5.", "-", "NaN", "Infinity", "1.5d", "91.7777", "-91", "99999999999999999999", "-0", "00", " 1.5", "+1.5"])(
      "latitude=%j llega al backend sin convertir ni normalizar",
      async (value) => {
        await module.GET(new Request(`${BASE}${path}?latitude=${encodeURIComponent(value)}&longitude=-64.18`));

        const params = forwarded();
        expect(params.get("latitude")).toBe(value);
        expect(params.get("longitude")).toBe("-64.18");
      },
    );

    it.each(["latitude", "longitude"])("sin %s, el backend la recibe ausente y no como 0 ni NaN", async (missing) => {
      const present = missing === "latitude" ? "longitude=2" : "latitude=1";

      await module.GET(new Request(`${BASE}${path}?${present}`));

      const params = forwarded();
      expect(params.has(missing)).toBe(false);
      expect(params.get(present.split("=")[0] as string)).toBe(present.split("=")[1]);
    });

    it("sin ninguna, el backend no recibe ningún parámetro", async () => {
      await module.GET(new Request(`${BASE}${path}`));

      expect([...forwarded().keys()]).toEqual([]);
    });
  });

  describe("POST /api/nearest-city: forma del contenido (FR-025)", () => {
    const json = { "content-type": "application/json" };

    function post(body: BodyInit, headers: Record<string, string> = json, query = ""): Request {
      return new Request(`${BASE}/api/nearest-city${query}`, { method: "POST", headers, body });
    }

    it.each([
      ["null", "null"],
      ["lista vacía", "[]"],
      ["lista de números", "[-31.42,-64.18]"],
      ["texto", '"texto"'],
      ["número", "42"],
      ["verdadero", "true"],
      ["objeto vacío", "{}"],
      ["solo latitud", '{"latitude":-31.42}'],
      ["solo longitud", '{"longitude":-64.18}'],
      ["otros nombres", '{"lat":-31.42,"lon":-64.18}'],
      ["latitud nula", '{"latitude":null,"longitude":-64.18}'],
      ["listas y objetos", '{"latitude":[1],"longitude":{}}'],
      ["booleanos", '{"latitude":true,"longitude":false}'],
      ["anidado", '{"location":{"latitude":-31.42,"longitude":-64.18}}'],
      ["números como texto", '{"latitude":"-31.42","longitude":"-64.18"}'],
      ["una coordenada como texto", '{"latitude":-31.42,"longitude":"-64.18"}'],
      ["textos vacíos", '{"latitude":"","longitude":""}'],
      ["latitud sobre 90", '{"latitude":90.0001,"longitude":0}'],
      ["latitud bajo -90", '{"latitude":-90.0001,"longitude":0}'],
      ["longitud sobre 180", '{"latitude":0,"longitude":180.0001}'],
      ["longitud bajo -180", '{"latitude":0,"longitude":-181}'],
      ["exponente fuera de rango", '{"latitude":9.1e1,"longitude":0}'],
      ["exponente desbordado", '{"latitude":1e400,"longitude":0}'],
      ["exponente negativo desbordado", '{"latitude":-1e400,"longitude":0}'],
      ["JSON cortado", '{"latitude":'],
      ["claves sin comillas", "{latitude:-31.42,longitude:-64.18}"],
      ["ceros a la izquierda", '{"latitude":01,"longitude":0}'],
      ["NaN", '{"latitude":NaN,"longitude":0}'],
      ["texto que no es JSON", "zqmbody"],
      ["vacío", ""],
      ["solo espacios", "   "],
    ])("contenido %s: 400 y sin llamar al backend (FR-025, FR-026, FR-028)", async (_label, body) => {
      const response = await nearestCity.POST(post(body));

      expect(response.status).toBe(400);
      expect(await response.json()).toEqual(invalidRequest);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it("un contenido que no es UTF-8 válido responde 400 (FR-025)", async () => {
      const response = await nearestCity.POST(
        post(new Uint8Array([0x7b, 0x22, 0x6c, 0x22, 0x3a, 0xff, 0xfe, 0x7d])),
      );

      expect(response.status).toBe(400);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it.each([
      ['{"latitude":-3.142e1,"longitude":-6.418E1}', { latitude: -31.42, longitude: -64.18 }],
      ['{"latitude":-31.42e0,"longitude":-64.18E+0}', { latitude: -31.42, longitude: -64.18 }],
      ['{ "longitude" : -64.18 , "latitude" : -31.42 }', { latitude: -31.42, longitude: -64.18 }],
      ['{"latitude":1e1,"longitude":1e1}', { latitude: 10, longitude: 10 }],
      ['{"latitude":90,"longitude":180}', { latitude: 90, longitude: 180 }],
      ['{"latitude":-90,"longitude":-180}', { latitude: -90, longitude: -180 }],
      ['{"latitude":9e1,"longitude":1.8e2}', { latitude: 90, longitude: 180 }],
      ['{"latitude":0,"longitude":0}', { latitude: 0, longitude: 0 }],
    ])("contenido %s: se acepta y se reenvía como números (FR-025)", async (body, expected) => {
      const response = await nearestCity.POST(post(body));

      expect(response.status).toBe(200);
      const [, init] = fetchMock.mock.calls[0] ?? [];
      expect(JSON.parse(String(init?.body))).toEqual(expected);
    });

    it("solo se reenvían la latitud y la longitud, no otros campos del contenido (FR-025)", async () => {
      await nearestCity.POST(post('{"latitude":1,"longitude":2,"extra":"zqm","__proto__":{"x":1}}'));

      const [, init] = fetchMock.mock.calls[0] ?? [];
      expect(JSON.parse(String(init?.body))).toEqual({ latitude: 1, longitude: 2 });
    });

    it("una consulta marcada como mal codificada responde 400 aunque el contenido sea válido (FR-079, FR-080)", async () => {
      const response = await nearestCity.POST(
        post('{"latitude":-31.42,"longitude":-64.18}', { ...json, [GUARD_HEADER]: BAD_QUERY }, "?x=%ZZ"),
      );

      expect(response.status).toBe(400);
      expect(await response.json()).toEqual(invalidRequest);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it("el 413 prevalece sobre la marca de consulta mal codificada (FR-080)", async () => {
      const response = await nearestCity.POST(
        post(`{"latitude":-31.42,"longitude":-64.18}${" ".repeat(1100)}`, { ...json, [GUARD_HEADER]: BAD_QUERY }, "?x=%ZZ"),
      );

      expect(response.status).toBe(413);
    });

    it("el 415 prevalece sobre la marca de consulta mal codificada (FR-080)", async () => {
      const response = await nearestCity.POST(
        post("{}", { "content-type": "text/plain", [GUARD_HEADER]: BAD_QUERY }, "?x=%ZZ"),
      );

      expect(response.status).toBe(415);
    });

    it.each(["GET", "PUT", "PATCH", "DELETE"] as const)("%s responde 405 con el Allow real (FR-027, FR-028)", async (method) => {
      const handler = nearestCity[method] as (request: Request) => Promise<Response> | Response;
      expect(handler, `la ruta exporta ${method}`).toBeTypeOf("function");

      const response = await handler(new Request(`${BASE}/api/nearest-city`, { method }));

      expect(response.status).toBe(405);
      expect(response.headers.get("allow")).toBe("OPTIONS, POST");
      expect(await response.json()).toEqual(invalidRequest);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it("OPTIONS responde 204 sin cuerpo y con el Allow real (FR-027)", async () => {
      const response = await nearestCity.OPTIONS();

      expect(response.status).toBe(204);
      expect(response.headers.get("allow")).toBe("OPTIONS, POST");
      expect(await response.text()).toBe("");
    });
  });

  describe("rutas de la API que no se publican (FR-027, FR-028)", () => {
    it.each(["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"] as const)(
      "%s responde 404 con el cuerpo del contrato, sin Allow y sin llamar al backend",
      async (method) => {
        const handler = notFoundRoute[method] as () => Response | Promise<Response>;
        expect(handler, `la ruta exporta ${method}`).toBeTypeOf("function");

        const response = await handler();

        expect(response.status).toBe(404);
        expect(response.headers.get("content-type")).toContain("application/json");
        expect(response.headers.get("allow")).toBeNull();
        expect(await response.json()).toEqual(invalidRequest);
        expect(fetchMock).not.toHaveBeenCalled();
      },
    );
  });
});
