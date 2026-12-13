// @vitest-environment node
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  CLOSE_GRACE_MS,
  LOCATION_ALLOW,
  READ_ALLOW,
  locationOperationMethods,
  notFound,
  readOperationMethods,
  rejection,
  unknownRouteMethods,
} from "@/lib/api-responses";
import type { components } from "@/lib/api-types";

const invalidRequest = { code: "INVALID_REQUEST" } satisfies components["schemas"]["Error"];

describe("rejection (005, FR-028)", () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it.each([400, 413, 415] as const)("el %i lleva el cuerpo de error del contrato y es JSON", async (status) => {
    const response = rejection(status);

    expect(response.status).toBe(status);
    expect(response.headers.get("content-type")).toContain("application/json");
    expect(await response.json()).toEqual(invalidRequest);
  });

  it.each([413, 415] as const)(
    "el %i cierra la conexión: el cliente puede seguir enviando un contenido que no se lee (005, FR-021, SC-005)",
    (status) => {
      expect(rejection(status).headers.get("connection")).toBe("close");
    },
  );

  it("el 400 no cierra la conexión: el contenido se leyó entero", () => {
    expect(rejection(400).headers.get("connection")).toBeNull();
  });

  it("avisa una sola vez, cuando el consumidor ya tomó el cuerpo y antes del cierre (005, FR-021)", async () => {
    vi.useFakeTimers();
    const delivered = vi.fn();
    const reader = rejection(413, delivered).body?.getReader();
    if (reader === undefined) throw new Error("el rechazo debe llevar cuerpo");

    expect(delivered, "todavía nadie leyó el cuerpo").not.toHaveBeenCalled();
    const first = await reader.read();
    expect(new TextDecoder().decode(first.value)).toBe('{"code":"INVALID_REQUEST"}');
    const closing = reader.read();
    expect(delivered, "no en el mismo turno en que se toma el cuerpo").not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(0);
    expect(delivered, "tomado el cuerpo, falta solo el cierre").toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(CLOSE_GRACE_MS);
    expect((await closing).done).toBe(true);
    expect(delivered).toHaveBeenCalledTimes(1);
  });

  it("sin aviso que dar, el cuerpo se lee igual (005, FR-028)", async () => {
    expect(await rejection(415).text()).toBe('{"code":"INVALID_REQUEST"}');
  });

  it("los rechazos por contenido dejan un margen al cliente antes de terminar de entregarse; el 400 no (005, FR-021)", async () => {
    vi.useFakeTimers();
    const settled = vi.fn();

    const text = rejection(413).text();
    void text.then(settled);
    await vi.advanceTimersByTimeAsync(CLOSE_GRACE_MS - 1);
    expect(settled, "todavía dentro del margen").not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    expect(await text).toBe('{"code":"INVALID_REQUEST"}');

    // El 400 se entrega sin esperar: no hay ningún temporizador pendiente.
    expect(await rejection(400).text()).toBe('{"code":"INVALID_REQUEST"}');
  });
});

describe("rutas y métodos que la API no atiende (005, FR-027, FR-028)", () => {
  it("una ruta desconocida responde 404 con el cuerpo del contrato y sin Allow", async () => {
    const response = notFound();

    expect(response.status).toBe(404);
    expect(response.headers.get("content-type")).toContain("application/json");
    expect(response.headers.get("allow")).toBeNull();
    expect(await response.json()).toEqual(invalidRequest);
  });

  it("las rutas de lectura anuncian GET, HEAD y OPTIONS", () => {
    expect(READ_ALLOW).toBe("GET, HEAD, OPTIONS");
    expect(LOCATION_ALLOW).toBe("OPTIONS, POST");
  });

  it.each(["POST", "PUT", "PATCH", "DELETE"] as const)(
    "una ruta de lectura responde %s con 405, el cuerpo del contrato y el Allow real",
    async (method) => {
      const response = readOperationMethods()[method]();

      expect(response.status).toBe(405);
      expect(response.headers.get("allow")).toBe(READ_ALLOW);
      expect(response.headers.get("content-type")).toContain("application/json");
      expect(await response.json()).toEqual(invalidRequest);
    },
  );

  it.each(["GET", "PUT", "PATCH", "DELETE"] as const)(
    "la operación de ubicación responde %s con 405 y el Allow real",
    async (method) => {
      const response = locationOperationMethods()[method]();

      expect(response.status).toBe(405);
      expect(response.headers.get("allow")).toBe(LOCATION_ALLOW);
      expect(await response.json()).toEqual(invalidRequest);
    },
  );

  it("OPTIONS responde 204 sin cuerpo y con el Allow real de cada ruta", async () => {
    for (const [handlers, allow] of [
      [readOperationMethods(), READ_ALLOW],
      [locationOperationMethods(), LOCATION_ALLOW],
    ] as const) {
      const response = handlers.OPTIONS();

      expect(response.status).toBe(204);
      expect(response.headers.get("allow")).toBe(allow);
      expect(await response.text()).toBe("");
    }
  });

  it.each(["POST", "PUT", "PATCH", "DELETE", "OPTIONS"] as const)(
    "una ruta desconocida responde %s con 404, incluido OPTIONS",
    async (method) => {
      const response = unknownRouteMethods()[method]();

      expect(response.status).toBe(404);
      expect(await response.json()).toEqual(invalidRequest);
    },
  );
});
