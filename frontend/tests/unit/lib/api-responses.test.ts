// @vitest-environment node
import { afterEach, describe, expect, it, vi } from "vitest";
import { CLOSE_GRACE_MS, rejection } from "@/lib/api-responses";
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
