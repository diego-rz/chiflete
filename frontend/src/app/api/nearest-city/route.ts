import type { components } from "@/lib/api-types";
import { rejection } from "@/lib/api-responses";
import { callBackend } from "@/lib/backend-client";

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
 * lectura acotada (413, cancelándola) → forma (400). Ni el tipo ni el tamaño declarado leen el contenido.
 */
export async function POST(request: Request): Promise<Response> {
  if (!JSON_TYPE.test(request.headers.get("content-type") ?? "")) return rejection(415);
  if (declaredSize(request) > MAX_CONTENT_BYTES) return rejection(413);

  const content = await readBounded(request);
  if (!content.complete) return rejection(413, content.release);

  let location: UserLocation;
  try {
    location = JSON.parse(content.text) as UserLocation;
  } catch {
    return rejection(400);
  }
  const forwarded: UserLocation = { latitude: location.latitude, longitude: location.longitude };
  return callBackend(
    "NEAREST_CITY",
    "/api/v1/nearest-city",
    { method: "POST", body: JSON.stringify(forwarded) },
    request.signal,
  );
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
  return { complete: true, text: new TextDecoder().decode(Buffer.concat(pieces)) };
}
