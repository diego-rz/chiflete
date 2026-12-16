"use client";

import { useCallback, useEffect, useRef } from "react";

/**
 * Lanza peticiones y aplica solo la respuesta de la más reciente: las anteriores se abortan y, si
 * aun así responden, se descartan (Edge Cases, "Respuestas fuera de orden"). Un fallo de la más
 * reciente llega a `onError` con su causa, para distinguir la saturación (005, FR-014). Con
 * `delayMs`, la petición espera ese tiempo y volver a lanzar otra, o cancelar, la descarta (FR-012).
 */
export function useLatestRequest() {
  const current = useRef<AbortController | null>(null);

  const cancel = useCallback(() => {
    current.current?.abort();
    current.current = null;
  }, []);

  const run = useCallback(
    <T,>(
      request: (signal: AbortSignal) => Promise<T>,
      onResult: (value: T) => void,
      onError?: (error: unknown) => void,
      /** Pausa antes de lanzar la petición; volver a llamar a `run` o a `cancel` durante ella la descarta (005, FR-012). */
      delayMs = 0,
    ) => {
      current.current?.abort();
      const controller = new AbortController();
      current.current = controller;
      const start = () =>
        request(controller.signal).then(
          (value) => {
            if (current.current === controller) onResult(value);
          },
          (error: unknown) => {
            if (current.current === controller) onError?.(error);
          },
        );
      if (delayMs <= 0) {
        start();
        return;
      }
      const timer = setTimeout(start, delayMs);
      controller.signal.addEventListener("abort", () => clearTimeout(timer), { once: true });
    },
    [],
  );

  useEffect(() => cancel, [cancel]);

  return { run, cancel };
}
