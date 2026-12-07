// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GET } from "@/app/api/daily-forecast/route";

describe("GET /api/daily-forecast", () => {
  const fetchMock = vi.fn<typeof fetch>();
  const logMock = vi.fn<(message: string) => void>();

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation(logMock);
    fetchMock.mockReset();
    logMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("pide al backend el pronóstico con las coordenadas de la ciudad y reenvía la respuesta", async () => {
    const forecast = '{"measurementSystem":"METRIC","days":[{"date":"2026-12-04","uvIndex":9}]}';
    fetchMock.mockResolvedValue(new Response(forecast, { status: 200, headers: { "content-type": "application/json" } }));

    const response = await GET(
      new Request("http://localhost:3000/api/daily-forecast?latitude=-31.4135&longitude=-64.18105"),
    );

    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://backend.internal:8080/api/v1/daily-forecast?latitude=-31.4135&longitude=-64.18105",
    );
    expect(response.status).toBe(200);
    expect(response.headers.get("content-type")).toBe("application/json");
    expect(await response.text()).toBe(forecast);
  });

  it("reenvía el estado y el cuerpo de error del backend", async () => {
    fetchMock.mockResolvedValue(
      new Response('{"code":"PROVIDER_UNAVAILABLE"}', {
        status: 502,
        headers: { "content-type": "application/json" },
      }),
    );

    const response = await GET(new Request("http://localhost:3000/api/daily-forecast?latitude=1&longitude=2"));

    expect(response.status).toBe(502);
    expect(await response.text()).toBe('{"code":"PROVIDER_UNAVAILABLE"}');
  });

  it("si el backend es inaccesible devuelve 502 con el código del contrato", async () => {
    fetchMock.mockRejectedValue(new TypeError("fetch failed"));

    const response = await GET(new Request("http://localhost:3000/api/daily-forecast?latitude=1&longitude=2"));

    expect(response.status).toBe(502);
    expect(await response.json()).toEqual({ code: "PROVIDER_UNAVAILABLE" });
  });

  it("si el backend no responde a tiempo devuelve 504 con el código del contrato", async () => {
    fetchMock.mockRejectedValue(new DOMException("timed out", "TimeoutError"));

    const response = await GET(new Request("http://localhost:3000/api/daily-forecast?latitude=1&longitude=2"));

    expect(response.status).toBe(504);
    expect(await response.json()).toEqual({ code: "PROVIDER_TIMEOUT" });
  });

  it("registra la operación DAILY_FORECAST sin la query string", async () => {
    fetchMock.mockResolvedValue(new Response("{}", { status: 200 }));

    await GET(new Request("http://localhost:3000/api/daily-forecast?latitude=-31.4135&longitude=-64.18105"));

    expect(logMock).toHaveBeenCalledTimes(1);
    const line = String(logMock.mock.calls[0]?.[0]);
    expect(JSON.parse(line)).toMatchObject({ operation: "DAILY_FORECAST", outcome: "SUCCESS", status: 200 });
    expect(line).not.toContain("31.4135");
    expect(line).not.toContain("64.18105");
    expect(line).not.toContain("latitude");
    expect(line).not.toContain("daily-forecast");
  });
});
