// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { callBackend } from "@/lib/backend-client";

describe("callBackend", () => {
  const fetchMock = vi.fn<typeof fetch>();
  const logs: string[] = [];

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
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

  it("lee BACKEND_URL en cada llamada", async () => {
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));

    vi.stubEnv("BACKEND_URL", "http://uno:8080");
    await callBackend("SEARCH", "/api/v1/cities?query=cordoba");
    vi.stubEnv("BACKEND_URL", "http://dos:8080");
    await callBackend("SEARCH", "/api/v1/cities?query=cordoba");

    expect(fetchMock.mock.calls.map(([url]) => String(url))).toEqual([
      "http://uno:8080/api/v1/cities?query=cordoba",
      "http://dos:8080/api/v1/cities?query=cordoba",
    ]);
  });

  it("aborta a los 5000 ms con AbortSignal.timeout", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    const timeoutSpy = vi.spyOn(AbortSignal, "timeout");
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));

    await callBackend("CURRENT_WEATHER", "/api/v1/current-weather?latitude=1&longitude=2");

    expect(timeoutSpy).toHaveBeenCalledWith(5000);
    const init = fetchMock.mock.calls[0]?.[1];
    expect(init?.signal).toBe(timeoutSpy.mock.results[0]?.value);
  });

  it("reenvía el estado y el cuerpo del backend", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    fetchMock.mockImplementation(
      async () =>
        new Response('{"code":"PROVIDER_UNAVAILABLE"}', {
          status: 502,
          headers: { "content-type": "application/json" },
        }),
    );

    const response = await callBackend("SEARCH", "/api/v1/cities?query=cordoba");

    expect(response.status).toBe(502);
    expect(response.headers.get("content-type")).toBe("application/json");
    expect(await response.json()).toEqual({ code: "PROVIDER_UNAVAILABLE" });
  });

  it("registra una línea JSON sin la query string ni IPs", async () => {
    vi.stubEnv("BACKEND_URL", "http://203.0.113.7:8080");
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));

    await callBackend("SEARCH", "/api/v1/cities?query=cordoba&offset=0&limit=5");

    expect(logs).toHaveLength(1);
    const entry = JSON.parse(logs[0] ?? "{}") as Record<string, unknown>;
    expect(entry).toMatchObject({ operation: "SEARCH", outcome: "SUCCESS", status: 200 });
    expect(entry.durationMs).toBeTypeOf("number");
    expect(logs[0]).not.toContain("cordoba");
    expect(logs[0]).not.toContain("query");
    expect(logs[0]).not.toContain("203.0.113.7");
  });

  it("si el backend no responde en 5000 ms devuelve 504 PROVIDER_TIMEOUT y lo registra", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    fetchMock.mockRejectedValue(new DOMException("The operation timed out.", "TimeoutError"));

    const response = await callBackend("SEARCH", "/api/v1/cities?query=cordoba");

    expect(response.status).toBe(504);
    expect(response.headers.get("content-type")).toBe("application/json");
    expect(await response.json()).toEqual({ code: "PROVIDER_TIMEOUT" });
    const entry = JSON.parse(logs[0] ?? "{}") as Record<string, unknown>;
    expect(entry).toMatchObject({ operation: "SEARCH", outcome: "TIMEOUT", status: 504 });
  });

  it("si el backend es inaccesible devuelve 502 PROVIDER_UNAVAILABLE sin detalles", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    fetchMock.mockRejectedValue(new TypeError("fetch failed: connect ECONNREFUSED 10.0.0.5:8080"));

    const response = await callBackend("CURRENT_WEATHER", "/api/v1/current-weather?latitude=1&longitude=2");

    expect(response.status).toBe(502);
    const body = await response.text();
    expect(JSON.parse(body)).toEqual({ code: "PROVIDER_UNAVAILABLE" });
    expect(body).not.toContain("ECONNREFUSED");
    const entry = JSON.parse(logs[0] ?? "{}") as Record<string, unknown>;
    expect(entry).toMatchObject({ operation: "CURRENT_WEATHER", outcome: "UNAVAILABLE", status: 502 });
    expect(logs[0]).not.toContain("10.0.0.5");
  });

  it("hace un POST con el cuerpo JSON y no registra el cuerpo (002, FR-020)", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    const timeoutSpy = vi.spyOn(AbortSignal, "timeout");
    fetchMock.mockImplementation(
      async () =>
        new Response('{"city":{"id":1,"name":"X","latitude":0,"longitude":0},"distance":1.7}', {
          status: 200,
          headers: { "content-type": "application/json" },
        }),
    );
    const body = JSON.stringify({ latitude: -31.42, longitude: -64.18 });

    const response = await callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body });

    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({ distance: 1.7 });
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(String(url)).toBe("http://backend:8080/api/v1/nearest-city");
    expect(init?.method).toBe("POST");
    expect(init?.body).toBe(body);
    expect(new Headers(init?.headers).get("content-type")).toBe("application/json");
    expect(timeoutSpy).toHaveBeenCalledWith(5000);
    expect(logs).toHaveLength(1);
    const entry = JSON.parse(logs[0] ?? "{}") as Record<string, unknown>;
    expect(entry).toMatchObject({ operation: "NEAREST_CITY", outcome: "SUCCESS", status: 200 });
    expect(logs[0]).not.toContain("31.42");
    expect(logs[0]).not.toContain("64.18");
    expect(logs[0]).not.toContain("nearest-city");
  });

  it("un POST que no llega al backend también se traduce a 504/502", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    const body = JSON.stringify({ latitude: -31.42, longitude: -64.18 });

    fetchMock.mockRejectedValueOnce(new DOMException("The operation timed out.", "TimeoutError"));
    const timedOut = await callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body });
    fetchMock.mockRejectedValueOnce(new TypeError("fetch failed"));
    const unavailable = await callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body });

    expect(timedOut.status).toBe(504);
    expect(await timedOut.json()).toEqual({ code: "PROVIDER_TIMEOUT" });
    expect(unavailable.status).toBe(502);
    expect(await unavailable.json()).toEqual({ code: "PROVIDER_UNAVAILABLE" });
    expect(logs.join("\n")).not.toContain("31.42");
  });

  it("reenvía los 4xx y 5xx del backend tal cual", async () => {
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
    for (const [status, code] of [
      [400, "INVALID_REQUEST"],
      [502, "PROVIDER_UNAVAILABLE"],
      [504, "PROVIDER_TIMEOUT"],
    ] as const) {
      fetchMock.mockResolvedValueOnce(
        new Response(JSON.stringify({ code }), { status, headers: { "content-type": "application/json" } }),
      );
      const response = await callBackend("SEARCH", "/api/v1/cities?query=cordoba");
      expect(response.status).toBe(status);
      expect(await response.json()).toEqual({ code });
    }
  });
});

/** 005, US1: señal del cliente (FR-011, FR-056) y saturación (FR-054). */
describe("callBackend con la señal del cliente y la saturación", () => {
  const fetchMock = vi.fn<typeof fetch>();
  const logs: string[] = [];

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend:8080");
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

  function entry(): Record<string, unknown> {
    expect(logs).toHaveLength(1);
    return JSON.parse(logs[0] ?? "{}") as Record<string, unknown>;
  }

  it("combina la señal del cliente con la de 5 s: la llamada se aborta con cualquiera de las dos (005, FR-011)", async () => {
    const timeouts = [new AbortController(), new AbortController()];
    vi.spyOn(AbortSignal, "timeout").mockReturnValueOnce(timeouts[0]!.signal).mockReturnValueOnce(timeouts[1]!.signal);
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));
    const client = new AbortController();
    const other = new AbortController();

    await callBackend("SEARCH", "/api/v1/cities?query=cordoba", undefined, client.signal);
    await callBackend("SEARCH", "/api/v1/cities?query=cordoba", undefined, other.signal);

    const [byClient, byTimeout] = fetchMock.mock.calls.map(([, init]) => init?.signal);
    expect(byClient?.aborted).toBe(false);
    expect(byTimeout?.aborted).toBe(false);
    client.abort();
    expect(byClient?.aborted).toBe(true);
    expect(byTimeout?.aborted).toBe(false);
    timeouts[1]!.abort(new DOMException("timed out", "TimeoutError"));
    expect(byTimeout?.aborted).toBe(true);
    expect(other.signal.aborted).toBe(false);
  });

  it("sin señal del cliente usa exactamente la de 5 s, sin combinarla (005, FR-011)", async () => {
    const timeoutSpy = vi.spyOn(AbortSignal, "timeout");
    const anySpy = vi.spyOn(AbortSignal, "any");
    fetchMock.mockImplementation(async () => new Response("{}", { status: 200 }));

    await callBackend("SEARCH", "/api/v1/cities?query=cordoba");

    expect(anySpy).not.toHaveBeenCalled();
    expect(fetchMock.mock.calls[0]?.[1]?.signal).toBe(timeoutSpy.mock.results[0]?.value);
  });

  it("si el cliente abandona, responde sin lanzar y registra CANCELLED con nivel informativo (005, FR-056)", async () => {
    fetchMock.mockImplementation(
      (_input, init) =>
        new Promise<Response>((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => reject(init.signal?.reason), { once: true });
        }),
    );
    const client = new AbortController();

    const pending = callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body: "{}" }, client.signal);
    client.abort();
    const response = await pending;

    expect(response).toBeInstanceOf(Response);
    expect(response.status).not.toBe(502);
    expect(response.status).not.toBe(504);
    expect(entry()).toMatchObject({ operation: "NEAREST_CITY", outcome: "CANCELLED", "log.level": "INFO" });
  });

  it("un cliente que ya se había ido no llega a pedir nada útil: se registra CANCELLED (005, FR-056)", async () => {
    fetchMock.mockImplementation(async (_input, init) => {
      throw init?.signal?.reason;
    });
    const client = new AbortController();
    client.abort();

    await callBackend("SEARCH", "/api/v1/cities?query=cordoba", undefined, client.signal);

    expect(entry()).toMatchObject({ outcome: "CANCELLED", "log.level": "INFO" });
  });

  it("con una señal del cliente que no se aborta, el tiempo agotado sigue siendo TIMEOUT (005, FR-056)", async () => {
    fetchMock.mockRejectedValue(new DOMException("The operation timed out.", "TimeoutError"));

    const response = await callBackend("SEARCH", "/api/v1/cities?query=cordoba", undefined, new AbortController().signal);

    expect(response.status).toBe(504);
    expect(entry()).toMatchObject({ outcome: "TIMEOUT", status: 504 });
  });

  it("un 503 con SERVICE_BUSY se reenvía igual y se registra como SERVICE_BUSY (005, FR-054)", async () => {
    fetchMock.mockResolvedValue(
      new Response('{"code":"SERVICE_BUSY"}', { status: 503, headers: { "content-type": "application/json" } }),
    );

    const response = await callBackend("CURRENT_WEATHER", "/api/v1/current-weather?latitude=1&longitude=2");

    expect(response.status).toBe(503);
    expect(response.headers.get("content-type")).toBe("application/json");
    expect(await response.json()).toEqual({ code: "SERVICE_BUSY" });
    expect(entry()).toMatchObject({ operation: "CURRENT_WEATHER", outcome: "SERVICE_BUSY", status: 503 });
  });

  it("solo un 503 con ese código es saturación: otro código, otro estado o un cuerpo ilegible son ERROR (005, FR-054)", async () => {
    const json = { "content-type": "application/json" };
    const cases: [number, string][] = [
      [503, '{"code":"PROVIDER_UNAVAILABLE"}'],
      [503, "no es JSON"],
      [503, ""],
      [503, "null"],
      [502, '{"code":"SERVICE_BUSY"}'],
      [429, '{"code":"SERVICE_BUSY"}'],
    ];
    for (const [status, body] of cases) {
      fetchMock.mockResolvedValueOnce(new Response(body, { status, headers: json }));
      const response = await callBackend("SEARCH", "/api/v1/cities?query=cordoba");
      expect(response.status).toBe(status);
      expect(await response.text()).toBe(body);
    }

    const outcomes = logs.map((line) => (JSON.parse(line) as Record<string, unknown>).outcome);
    expect(outcomes).toEqual(cases.map(() => "ERROR"));
  });
});
