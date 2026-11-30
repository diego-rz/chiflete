"use client";

import { useSyncExternalStore } from "react";
import type { components } from "@/lib/api-types";

export type UserLocation = components["schemas"]["UserLocation"];

/** Por qué no se obtuvo la ubicación: permiso denegado (FR-012) o no disponible (FR-013). */
export type LocateError = "denied" | "unavailable";

/**
 * Opciones de la detección (research R8): sin alta precisión (más rápida; la precisión se reduce a
 * ~1 km de todos modos), 10 s desde que el usuario concede el permiso (FR-004) y sin posiciones
 * guardadas por el navegador: cada pulsación detecta la ubicación de nuevo (Edge Cases, "Usuario en
 * movimiento").
 */
const POSITION_OPTIONS: PositionOptions = { enableHighAccuracy: false, timeout: 10_000, maximumAge: 0 };

/** El navegador solo ofrece la ubicación en contexto seguro (HTTPS o localhost) (FR-003). */
export function isGeolocationAvailable(): boolean {
  return typeof window !== "undefined" && window.isSecureContext && "geolocation" in navigator;
}

const noSubscription = () => () => undefined;

/**
 * Disponibilidad evaluada en el cliente tras hidratar: el HTML del servidor nunca incluye el botón,
 * así que no hay desajuste de hidratación (research R8).
 */
export function useGeolocationAvailable(): boolean {
  return useSyncExternalStore(noSubscription, isGeolocationAvailable, () => false);
}

/** 2 decimales (~1 km), con el mismo redondeo que el backend (FR-018, research R7). */
function reduce(value: number): number {
  return Math.round(value * 100) / 100;
}

/**
 * Pide la ubicación al navegador. Solo debe llamarse desde la acción del usuario: nunca al abrir
 * la aplicación (FR-002). Devuelve la ubicación ya reducida a ~1 km; nada se guarda. Si falla,
 * rechaza con un {@link LocateError}: `PERMISSION_DENIED` (1) → "denied"; `POSITION_UNAVAILABLE`
 * (2) y `TIMEOUT` (3, a los 10 s, FR-004) → "unavailable".
 */
export function locate(): Promise<UserLocation> {
  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => resolve({ latitude: reduce(coords.latitude), longitude: reduce(coords.longitude) }),
      (error) => reject((error.code === error.PERMISSION_DENIED ? "denied" : "unavailable") satisfies LocateError),
      POSITION_OPTIONS,
    );
  });
}
