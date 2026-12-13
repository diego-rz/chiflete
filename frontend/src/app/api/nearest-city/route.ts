import type { components } from "@/lib/api-types";
import { locationOperationMethods, rejection } from "@/lib/api-responses";
import { callBackend } from "@/lib/backend-client";
import { BAD_QUERY, GUARD_HEADER } from "@/lib/request-guard";

type UserLocation = components["schemas"]["UserLocation"];

/** Tamaño máximo del contenido, en bytes (005, FR-020). */
const MAX_CONTENT_BYTES = 1024;

/** `application/json`, con o sin parámetros (juego de caracteres). `application/json5` o `text/json` no valen. */
const JSON_TYPE = /^\s*application\/json\s*(;|$)/i;

/**
 * POST /api/nearest-city → backend POST /api/v1/nearest-city (contract/openapi.yaml, 002). La
 * ubicación viaja en el cuerpo, nunca en la URL, y no se registra (FR-020 de 002).
 *
 * Es la única operación que acepta contenido, y lo acota (005, US2). Se rechaza en este orden, sin que
 * ninguna petición rechazada llegue al backend (FR-026, FR-080): tipo (415) → tamaño declarado (413) →
 * lectura acotada (413, cancelándola) → codificación de la consulta y forma del contenido (400). Ni el tipo
 * ni el tamaño declarado leen el contenido. La consulta no se usa, pero su codificación se comprueba como la
 * de las demás operaciones (FR-079), y solo después de la lectura acotada, para que el 413 prevalezca.
 */
export async function POST(request: Request): Promise<Response> {
  if (!JSON_TYPE.test(request.headers.get("content-type") ?? "")) return rejection(415);
  if (declaredSize(request) > MAX_CONTENT_BYTES) return rejection(413);

  const content = await readBounded(request);
  if (!content.complete) return rejection(413, content.release);

  if (request.headers.get(GUARD_HEADER) === BAD_QUERY) return rejection(400);
  const location = parseLocation(content.text);
  if (location === null) return rejection(400);
  return callBackend(
    "NEAREST_CITY",
    "/api/v1/nearest-city",
    { method: "POST", body: JSON.stringify(location) },
    request.signal,
  );
}

export const { GET, PUT, PATCH, DELETE, OPTIONS } = locationOperationMethods();

/**
 * La ubicación del contenido, o `null` si no es un objeto con latitud y longitud numéricas y dentro de
 * rango (005, FR-025). Se admite cualquier forma de número válida en JSON (`1e1`); un texto no vale como
 * número, y un exponente desbordado (`1e400`) no es finito. Solo se reenvían esos dos campos.
 */
function parseLocation(text: string): UserLocation | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return null;
  }
  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) return null;
  const { latitude, longitude } = parsed as Record<string, unknown>;
  if (!isCoordinate(latitude, 90) || !isCoordinate(longitude, 180)) return null;
  return { latitude, longitude };
}

function isCoordinate(value: unknown, limit: number): value is number {
  return typeof value === "number" && Number.isFinite(value) && value >= -limit && value <= limit;
}

/** Tamaño que declara el cliente, o 0 si no lo declara o no es un entero (se decide entonces al leer). */
function declaredSize(request: Request): number {
  const declared = request.headers.get("content-length");
  return declared !== null && /^\d+$/.test(declared) ? Number(declared) : 0;
}

/** El contenido leído, o la señal de que pasó del límite y hay que soltar la lectura. */
type Content = { complete: true; text: string } | { complete: false; release: () => void };

/**
 * Lee el contenido sin pasar de `MAX_CONTENT_BYTES`: al llegar el primer trozo que lo supera deja de
 * leer y no conserva ese trozo. Lo acumulado nunca pasa del límite, ofrezca lo que ofrezca el cliente
 * (SC-005). La lectura se cancela con `release`, que el rechazo llama al entregarse (ver `rejection`).
 */
async function readBounded(request: Request): Promise<Content> {
  if (request.body === null) return { complete: true, text: "" };
  const reader = request.body.getReader();
  const pieces: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_CONTENT_BYTES) {
      return { complete: false, release: () => void reader.cancel().catch(() => undefined) };
    }
    pieces.push(value);
  }
  try {
    return { complete: true, text: new TextDecoder("utf-8", { fatal: true }).decode(Buffer.concat(pieces)) };
  } catch {
    // Bytes que no son UTF-8 válido: no es un JSON, y se rechaza como cualquier otro contenido ilegible.
    return { complete: true, text: "" };
  }
}
