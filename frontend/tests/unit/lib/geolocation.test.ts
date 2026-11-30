import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { isGeolocationAvailable, locate } from "@/lib/geolocation";

type Success = (position: GeolocationPosition) => void;
type Failure = (error: GeolocationPositionError) => void;

const getCurrentPosition = vi.fn<(success: Success, failure: Failure, options?: PositionOptions) => void>();

function position(latitude: number, longitude: number): GeolocationPosition {
  return { coords: { latitude, longitude } } as GeolocationPosition;
}

function setEnvironment({ secure, geolocation }: { secure: boolean; geolocation: boolean }) {
  Object.defineProperty(window, "isSecureContext", { value: secure, configurable: true });
  if (geolocation) {
    Object.defineProperty(navigator, "geolocation", { value: { getCurrentPosition }, configurable: true });
  } else {
    // Sin la propiedad: "geolocation" in navigator es falso.
    Reflect.deleteProperty(navigator, "geolocation");
  }
}

describe("geolocation", () => {
  beforeEach(() => {
    getCurrentPosition.mockReset();
    setEnvironment({ secure: true, geolocation: true });
  });

  afterEach(() => {
    Reflect.deleteProperty(navigator, "geolocation");
  });

  it("está disponible en contexto seguro con navigator.geolocation", () => {
    expect(isGeolocationAvailable()).toBe(true);
  });

  it("pide una posición nueva en cada pulsación, sin alta precisión y con 10 s de espera", async () => {
    getCurrentPosition.mockImplementation((success) => success(position(-31.41666, -64.18333)));

    await locate();

    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    expect(getCurrentPosition.mock.calls[0]?.[2]).toEqual({ enableHighAccuracy: false, timeout: 10000, maximumAge: 0 });
  });

  it("reduce la precisión a 2 decimales antes de devolverla (FR-018)", async () => {
    getCurrentPosition.mockImplementation((success) => success(position(-31.41666, -64.18333)));

    await expect(locate()).resolves.toEqual({ latitude: -31.42, longitude: -64.18 });
  });

  it("redondea las mitades como Math.round, igual que el backend", async () => {
    getCurrentPosition.mockImplementation((success) => success(position(-31.415, 12.345)));

    await expect(locate()).resolves.toEqual({ latitude: -31.41, longitude: 12.35 });
  });

  function failWith(code: number) {
    getCurrentPosition.mockImplementation((_success, failure) =>
      failure({ code, message: "", PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }),
    );
  }

  it("permiso denegado → denied (FR-012)", async () => {
    failWith(1);
    await expect(locate()).rejects.toBe("denied");
  });

  it("ubicación no disponible o tiempo agotado → unavailable (FR-013, FR-004)", async () => {
    failWith(2);
    await expect(locate()).rejects.toBe("unavailable");
    failWith(3);
    await expect(locate()).rejects.toBe("unavailable");
  });

  it("no está disponible sin navigator.geolocation (FR-003)", () => {
    setEnvironment({ secure: true, geolocation: false });
    expect(isGeolocationAvailable()).toBe(false);
  });

  it("no está disponible fuera de un contexto seguro (FR-003)", () => {
    setEnvironment({ secure: false, geolocation: true });
    expect(isGeolocationAvailable()).toBe(false);
  });
});
