// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/**
 * Arranque de la guarda (005, research R6): se conecta una sola vez al canal de peticiones de Node, solo
 * en el entorno de Node, y un mensaje inesperado no la tumba. Que actúa de verdad sobre el servidor
 * compilado lo comprueban las pruebas E2E de peticiones no previstas.
 */

type Listener = (message: unknown, name: string) => void;
const listeners: Listener[] = [];

vi.mock("node:diagnostics_channel", () => ({
  subscribe: vi.fn((name: string, listener: Listener) => {
    expect(name).toBe("http.server.request.start");
    listeners.push(listener);
  }),
}));

describe("instrumentation (005, research R6)", () => {
  beforeEach(() => {
    vi.resetModules();
    listeners.length = 0;
    delete (globalThis as Record<symbol, unknown>)[Symbol.for("chiflete.requestGuard")];
    vi.spyOn(console, "error").mockImplementation(() => undefined);
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("en Node se suscribe al canal de peticiones, una sola vez aunque se arranque de nuevo", async () => {
    vi.stubEnv("NEXT_RUNTIME", "nodejs");
    const { register } = await import("@/instrumentation");

    await register();
    await register();

    expect(listeners).toHaveLength(1);
  });

  it("fuera de Node (el entorno de borde) no hace nada", async () => {
    vi.stubEnv("NEXT_RUNTIME", "edge");
    const { register } = await import("@/instrumentation");

    await register();

    expect(listeners).toHaveLength(0);
  });

  it("cada petición que entrega el canal pasa por la guarda", async () => {
    vi.stubEnv("NEXT_RUNTIME", "nodejs");
    const { register } = await import("@/instrumentation");
    await register();
    const request = { method: "POST", url: "/api/cities/", headers: { "x-chiflete-guard": "ok" } };

    listeners[0]?.({ request, response: {}, socket: {}, server: {} }, "http.server.request.start");

    expect(request.method).toBe("POST");
    expect(request.url).toBe("/api/not-found");
    expect(request.headers).not.toHaveProperty("x-chiflete-guard");
  });

  it("la respuesta que entrega el canal recibe las cabeceras de protección (005, US4)", async () => {
    vi.stubEnv("NEXT_RUNTIME", "nodejs");
    const { register } = await import("@/instrumentation");
    await register();
    const names: string[] = [];
    const response = { setHeader: (name: string) => void names.push(name.toLowerCase()) };

    listeners[0]?.(
      { request: { method: "GET", url: "/", headers: {} }, response, socket: {}, server: {} },
      "http.server.request.start",
    );

    expect(names.sort()).toEqual([
      "content-security-policy",
      "permissions-policy",
      "referrer-policy",
      "x-content-type-options",
      "x-frame-options",
    ]);
  });

  it.each([undefined, null, 42, "texto", {}, { request: null }, { request: "texto" }])(
    "un mensaje inesperado (%j) no lanza: lo registra sin datos y sigue",
    async (message) => {
      vi.stubEnv("NEXT_RUNTIME", "nodejs");
      const { register } = await import("@/instrumentation");
      await register();

      expect(() => listeners[0]?.(message, "http.server.request.start")).not.toThrow();
    },
  );
});
