import { readOperationMethods, rejection } from "@/lib/api-responses";
import { callBackend } from "@/lib/backend-client";
import { coordinates } from "@/lib/forwarded-coordinates";
import { BAD_QUERY, GUARD_HEADER } from "@/lib/request-guard";

/**
 * GET /api/daily-forecast?latitude&longitude → backend GET /api/v1/daily-forecast (004).
 * Las coordenadas son las de la ciudad mostrada, nunca la ubicación del usuario (FR-032), y se reenvían
 * como texto, sin convertirlas (005, FR-023).
 */
export async function GET(request: Request): Promise<Response> {
  if (request.headers.get(GUARD_HEADER) === BAD_QUERY) return rejection(400);
  return callBackend("DAILY_FORECAST", `/api/v1/daily-forecast?${coordinates(request)}`, undefined, request.signal);
}

export const { POST, PUT, PATCH, DELETE, OPTIONS } = readOperationMethods();
