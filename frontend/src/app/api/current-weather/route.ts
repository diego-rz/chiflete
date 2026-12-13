import { readOperationMethods, rejection } from "@/lib/api-responses";
import { callBackend } from "@/lib/backend-client";
import { coordinates } from "@/lib/forwarded-coordinates";
import { BAD_QUERY, GUARD_HEADER } from "@/lib/request-guard";

/**
 * GET /api/current-weather?latitude&longitude → backend GET /api/v1/current-weather. Las coordenadas se
 * reenvían como texto, sin convertirlas (005, FR-023): una ausente llega ausente, no como 0.
 */
export async function GET(request: Request): Promise<Response> {
  if (request.headers.get(GUARD_HEADER) === BAD_QUERY) return rejection(400);
  return callBackend("CURRENT_WEATHER", `/api/v1/current-weather?${coordinates(request)}`, undefined, request.signal);
}

export const { POST, PUT, PATCH, DELETE, OPTIONS } = readOperationMethods();
