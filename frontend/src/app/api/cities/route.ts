import { readOperationMethods, rejection } from "@/lib/api-responses";
import { callBackend } from "@/lib/backend-client";
import { BAD_QUERY, GUARD_HEADER } from "@/lib/request-guard";

/** La interfaz siempre muestra tandas de 5 resultados (FR-008, FR-009). */
const PAGE_SIZE = 5;

/**
 * GET /api/cities?query&offset → backend GET /api/v1/cities (contract/openapi.yaml).
 *
 * El texto y la posición de inicio se reenvían tal como llegan, como texto (005, FR-024): el formato lo decide
 * el backend, en un solo sitio, y aquí no se convierte nada. Solo se rechaza, sin llamar al backend, una
 * consulta con codificación no válida, que la guarda de peticiones marca (FR-079).
 */
export async function GET(request: Request): Promise<Response> {
  if (request.headers.get(GUARD_HEADER) === BAD_QUERY) return rejection(400);
  const params = new URL(request.url).searchParams;
  const search = new URLSearchParams();
  const query = params.get("query");
  if (query !== null) search.set("query", query);
  search.set("offset", params.get("offset") ?? "0");
  search.set("limit", String(PAGE_SIZE));
  return callBackend("SEARCH", `/api/v1/cities?${search.toString()}`, undefined, request.signal);
}

export const { POST, PUT, PATCH, DELETE, OPTIONS } = readOperationMethods();
