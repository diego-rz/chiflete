/**
 * Llamada del servidor Next.js al backend (solo se usa desde los Route Handlers).
 *
 * - Lee `BACKEND_URL` en cada llamada, en tiempo de ejecución (research R8).
 * - Corta a los 5 s (FR-022a).
 * - Si el cliente abandona la petición, aborta su llamada al backend (005, FR-011): combina la señal
 *   del cliente con la de 5 s y lo registra como CANCELLED, con nivel informativo (FR-056).
 * - Reenvía el estado y el cuerpo del backend sin redefinirlos (Principio I). Un 503 con el código
 *   SERVICE_BUSY se reenvía igual y se registra como SERVICE_BUSY (FR-054).
 * - Si el backend no responde a tiempo o es inaccesible, responde como él lo haría ante un fallo
 *   del proveedor: 504 PROVIDER_TIMEOUT o 502 PROVIDER_UNAVAILABLE, sin detalles (FR-022a, FR-023).
 * - Registra una línea JSON por llamada, sin la URL, la query string, el cuerpo ni IPs (FR-028a,
 *   FR-028b; en 002, el cuerpo lleva la ubicación del usuario: FR-020).
 */

import type { components } from "@/lib/api-types";

type ErrorBody = components["schemas"]["Error"];

export const BACKEND_TIMEOUT_MS = 5000;

/** Estado de la respuesta a un cliente que ya se fue: nadie la lee, y no es un 502 ni un 504. */
const CLIENT_CLOSED_REQUEST = 499;

export type Operation = "SEARCH" | "CURRENT_WEATHER" | "NEAREST_CITY" | "DAILY_FORECAST";

/** Petición con cuerpo JSON (002: `POST /api/v1/nearest-city`, research R10). */
export interface BackendRequestInit {
  method: "POST";
  body: string;
}

type Outcome = "SUCCESS" | "ERROR" | "SERVICE_BUSY" | "CANCELLED" | "TIMEOUT" | "UNAVAILABLE";

export async function callBackend(
  operation: Operation,
  pathAndQuery: string,
  init?: BackendRequestInit,
  /** Señal de la petición entrante: se aborta si el cliente se va (005, FR-011). */
  clientSignal?: AbortSignal,
): Promise<Response> {
  const started = performance.now();
  const url = `${process.env.BACKEND_URL ?? ""}${pathAndQuery}`;
  const timeout = AbortSignal.timeout(BACKEND_TIMEOUT_MS);
  try {
    const response = await fetch(url, {
      signal: clientSignal === undefined ? timeout : AbortSignal.any([clientSignal, timeout]),
      cache: "no-store",
      ...(init === undefined
        ? {}
        : { method: init.method, body: init.body, headers: { "content-type": "application/json" } }),
    });
    const body = await response.text();
    log(operation, outcomeOf(response.status, body), started, response.status);
    const headers = new Headers();
    const contentType = response.headers.get("content-type");
    if (contentType !== null) headers.set("content-type", contentType);
    return new Response(body, { status: response.status, headers });
  } catch (error) {
    // El cliente se fue: nadie lee la respuesta, y no es un fallo ni un tiempo agotado (FR-056).
    if (clientSignal?.aborted === true) {
      log(operation, "CANCELLED", started);
      return new Response(null, { status: CLIENT_CLOSED_REQUEST });
    }
    if (isTimeout(error)) {
      log(operation, "TIMEOUT", started, 504);
      return errorResponse(504, { code: "PROVIDER_TIMEOUT" });
    }
    log(operation, "UNAVAILABLE", started, 502);
    return errorResponse(502, { code: "PROVIDER_UNAVAILABLE" });
  }
}

/** "Saturado" solo con 503 y `{"code":"SERVICE_BUSY"}`; cualquier otro 503 es un error corriente (FR-054). */
function outcomeOf(status: number, body: string): Outcome {
  if (status >= 200 && status < 300) return "SUCCESS";
  if (status !== 503) return "ERROR";
  try {
    const parsed: unknown = JSON.parse(body);
    const code = typeof parsed === "object" && parsed !== null ? (parsed as Partial<ErrorBody>).code : undefined;
    return code === "SERVICE_BUSY" ? "SERVICE_BUSY" : "ERROR";
  } catch {
    return "ERROR";
  }
}

function errorResponse(status: number, body: ErrorBody): Response {
  return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
}

function isTimeout(error: unknown): boolean {
  return error instanceof DOMException && (error.name === "TimeoutError" || error.name === "AbortError");
}

function log(operation: Operation, outcome: Outcome, started: number, status?: number): void {
  console.log(
    JSON.stringify({
      "@timestamp": new Date().toISOString(),
      "log.level": outcome === "SUCCESS" || outcome === "CANCELLED" ? "INFO" : "WARN",
      operation,
      outcome,
      status,
      durationMs: Math.round(performance.now() - started),
    }),
  );
}
