// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GET as searchCities } from "@/app/api/cities/route";
import { GET as currentWeather } from "@/app/api/current-weather/route";
import { GET as dailyForecast } from "@/app/api/daily-forecast/route";
import { POST as nearestCity } from "@/app/api/nearest-city/route";

/**
 * Las cuatro rutas del proxy (005, US1): si el cliente abandona, la llamada al backend se aborta
 * (FR-011) y se registra CANCELLED con nivel informativo, no como fallo ni como tiempo agotado
 * (FR-056); una respuesta 503 con el código SERVICE_BUSY se registra como tal (FR-054). Se prueba
 * por lo que se observa: la señal que recibe `fetch` y la línea de registro, sin esperas.
 */

interface Route {
  operation: "SEARCH" | "CURRENT_WEATHER" | "NEAREST_CITY" | "DAILY_FORECAST";
  call: (signal: AbortSignal) => Promise<Response>;
  /** Texto de la petición que no puede aparecer en el registro (privacidad, FR-053). */
  private: string[];
}

const BASE = "http://localhost:3000";

// Las coordenadas (-77,77; -88,88) no pueden formar parte de una marca de tiempo (los segundos no
// pasan de 59), así que buscarlas en el registro no da falsos positivos con "@timestamp".

const routes: Route[] = [
  {
    operation: "SEARCH",
    call: (signal) => searchCities(new Request(`${BASE}/api/cities?query=cordoba&offset=0`, { signal })),
    private: ["cordoba"],
  },
  {
    operation: "CURRENT_WEATHER",
    call: (signal) => currentWeather(new Request(`${BASE}/api/current-weather?latitude=-77.77&longitude=-88.88`, { signal })),
    private: ["77.77", "88.88"],
  },
  {
    operation: "DAILY_FORECAST",
    call: (signal) => dailyForecast(new Request(`${BASE}/api/daily-forecast?latitude=-77.77&longitude=-88.88`, { signal })),
    private: ["77.77", "88.88"],
  },
  {
    operation: "NEAREST_CITY",
    call: (signal) =>
      nearestCity(
        new Request(`${BASE}/api/nearest-city`, {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ latitude: -77.77, longitude: -88.88 }),
          signal,
        }),
      ),
    private: ["77.77", "88.88"],
  },
];

describe("cancelación y saturación en las rutas del proxy", () => {
  const fetchMock = vi.fn<typeof fetch>();
  const logs: string[] = [];

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation((line: string) => {
      logs.push(line);
    });
    fetchMock.mockReset();
    logs.length = 0;
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  /** Una llamada que no responde hasta que se aborta, como `fetch` real: rechaza con el motivo de la señal. */
  function neverAnswers() {
    // Sin el temporizador real de 5 s, solo el abandono del cliente puede terminar la llamada: una
    // ruta que no lo propague falla enseguida y no deja un temporizador vivo detrás.
    vi.spyOn(AbortSignal, "timeout").mockImplementation(() => new AbortController().signal);
    fetchMock.mockImplementation(
      (_input, init) =>
        new Promise<Response>((_resolve, reject) => {
          const signal = init?.signal;
          if (signal?.aborted) return reject(signal.reason);
          signal?.addEventListener("abort", () => reject(signal.reason), { once: true });
        }),
    );
  }

  /** La señal con la que la ruta llamó al backend, una vez que lo hizo. */
  async function backendSignal(): Promise<AbortSignal> {
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    const signal = fetchMock.mock.calls[0]?.[1]?.signal;
    if (signal === undefined || signal === null) throw new Error("la ruta llamó al backend sin ninguna señal");
    return signal;
  }

  function logged(): Record<string, unknown>[] {
    return logs.map((line) => JSON.parse(line) as Record<string, unknown>);
  }

  describe.each(routes)("$operation", (route) => {
    it("si el cliente abandona, aborta la llamada al backend (005, FR-011)", async () => {
      neverAnswers();
      const client = new AbortController();

      const pending = route.call(client.signal);
      const signal = await backendSignal();
      expect(signal.aborted).toBe(false);

      client.abort();

      expect(signal.aborted).toBe(true);
      await pending;
    });

    it("lo registra como CANCELLED con nivel informativo, no como fallo ni tiempo agotado (005, FR-056)", async () => {
      neverAnswers();
      const client = new AbortController();

      const pending = route.call(client.signal);
      await backendSignal();
      client.abort();
      await vi.waitFor(() => expect(logs).toHaveLength(1));
      await pending;

      expect(logs).toHaveLength(1);
      const [entry] = logged();
      expect(entry).toMatchObject({ operation: route.operation, outcome: "CANCELLED", "log.level": "INFO" });
      expect(entry?.durationMs).toBeTypeOf("number");
      for (const text of route.private) expect(logs[0]).not.toContain(text);
      expect(logs[0]).not.toContain("backend.internal");
    });

    it("sin abandono, el tiempo agotado sigue siendo TIMEOUT y el fallo, UNAVAILABLE (005, FR-056)", async () => {
      const client = new AbortController();
      fetchMock.mockRejectedValueOnce(new DOMException("The operation timed out.", "TimeoutError"));
      const timedOut = await route.call(client.signal);
      fetchMock.mockRejectedValueOnce(new TypeError("fetch failed"));
      const failed = await route.call(client.signal);

      expect(timedOut.status).toBe(504);
      expect(failed.status).toBe(502);
      expect(logged()).toMatchObject([
        { operation: route.operation, outcome: "TIMEOUT", "log.level": "WARN" },
        { operation: route.operation, outcome: "UNAVAILABLE", "log.level": "WARN" },
      ]);
    });

    it("si el backend ya respondió, abandonar después no cambia el resultado (005, FR-056)", async () => {
      fetchMock.mockResolvedValue(new Response("{}", { status: 200, headers: { "content-type": "application/json" } }));
      const client = new AbortController();

      const response = await route.call(client.signal);
      client.abort();

      expect(response.status).toBe(200);
      expect(logged()).toMatchObject([{ operation: route.operation, outcome: "SUCCESS", status: 200 }]);
    });

    it("un 503 con SERVICE_BUSY se reenvía igual y se registra como SERVICE_BUSY (005, FR-054)", async () => {
      fetchMock.mockResolvedValue(
        new Response('{"code":"SERVICE_BUSY"}', { status: 503, headers: { "content-type": "application/json" } }),
      );

      const response = await route.call(new AbortController().signal);

      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ code: "SERVICE_BUSY" });
      expect(logs).toHaveLength(1);
      expect(logged()[0]).toMatchObject({ operation: route.operation, outcome: "SERVICE_BUSY", status: 503 });
      for (const text of route.private) expect(logs[0]).not.toContain(text);
    });

    it("un 503 sin el código SERVICE_BUSY sigue siendo un error corriente (005, FR-054)", async () => {
      fetchMock.mockResolvedValueOnce(
        new Response('{"code":"PROVIDER_UNAVAILABLE"}', { status: 503, headers: { "content-type": "application/json" } }),
      );
      const withOtherCode = await route.call(new AbortController().signal);
      fetchMock.mockResolvedValueOnce(
        new Response("Service Unavailable", { status: 503, headers: { "content-type": "text/plain" } }),
      );
      const withoutJson = await route.call(new AbortController().signal);

      expect(withOtherCode.status).toBe(503);
      expect(await withOtherCode.json()).toEqual({ code: "PROVIDER_UNAVAILABLE" });
      expect(withoutJson.status).toBe(503);
      expect(logged()).toMatchObject([
        { operation: route.operation, outcome: "ERROR", status: 503 },
        { operation: route.operation, outcome: "ERROR", status: 503 },
      ]);
    });
  });
});
