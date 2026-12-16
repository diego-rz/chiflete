/**
 * Guarda de peticiones (005, FR-027, FR-079, research R6, ADR 0006): decide sobre cada petición antes
 * de que Next.js la procese, porque hay respuestas que Next.js genera sin pasar por los Route Handlers
 * (redirecciones de normalización, rutas de página y de recursos estáticos, métodos desconocidos).
 *
 * No responde: cambia la petición para que lo que Next.js ya sabe hacer dé la respuesta uniforme.
 *
 * - **Cabeceras de protección** (005, US4, FR-031 a FR-036, FR-038, research R7). Fija en la respuesta las
 *   cinco de `security-headers.ts` antes de decidir nada, así que las llevan también las respuestas que
 *   Next.js genera por su cuenta (404 y 405 de texto plano, redirecciones). Con `setHeader`, que
 *   sustituye: si `headers()` de Next.js pone la misma, queda una sola.
 *
 * - **Sin almacenamiento en la API** (005, US8, FR-071). Las respuestas de `/api/*`, también las de error y las
 *   que Next.js genera por su cuenta, llevan `Cache-Control: no-store`, fijado con `setHeader` (una sola vez,
 *   aunque `headers()` de Next.js ponga el mismo). Las páginas y los recursos estáticos no lo llevan.
 *
 * - **Destino**. Solo se entiende un camino (`/...`) o una URL absoluta, de la que se toma el camino y la
 *   consulta. Cualquier otro destino (`*`, `host:80`, vacío...) se dirige a la ruta que responde 404.
 * - **Método**. En la página y en los recursos estáticos solo se admiten GET y HEAD; en `/api/*`, los siete
 *   que un Route Handler puede atender. Cualquier otro (POST sobre la página incluido, que Next.js
 *   trataría como una posible acción de servidor y leería) pasa a `DELETE`, que cada destino responde con
 *   su 405 o, en una ruta de la API que no se publica, con su 404. Un recurso de `/_next/static` que existe
 *   en el build se dirige además a la página, que da el 405: la respuesta de Next.js sería un 500.
 * - **Rutas internas**. De `/_next/` solo se publica `/_next/static/`. Todo lo demás (el optimizador de
 *   imágenes, `/_next/data`, el canal de recarga...) se dirige a la ruta 404 con cualquier método, sin llegar a
 *   Next.js: la ruta de imágenes no se publica (`images.unoptimized`) y atenderla escribiría una caché en disco,
 *   que el sistema de archivos en solo lectura de la imagen impide. El 404 va antes que el 405 (FR-080).
 * - **Segmentos de punto**. Un camino con un segmento `.` o `..`, también codificado (`%2e`), se dirige a la
 *   ruta 404: Next.js lo normalizaría y la decisión sobre la ruta y la consulta se tomaría sobre otro camino.
 * - **Camino de la API**. Con barra final o con codificación no válida, Next.js lo redirigiría o lo
 *   rechazaría por su cuenta: se dirige a la ruta que responde 404 con el cuerpo del contrato.
 * - **Consulta de la API**. Next.js normaliza la consulta antes del Route Handler, así que una con
 *   codificación no válida se marca en una cabecera interna y es el Route Handler quien responde 400. La
 *   cabecera se borra siempre antes de decidir: lo que envíe el cliente con ese nombre no tiene efecto.
 *
 * **Nunca lanza**: si algo falla, la petición sigue su curso y se registra una línea sin datos de ella.
 */

import { readdirSync } from "node:fs";
import { join } from "node:path";
import { API_CACHE_CONTROL, securityHeaders } from "./security-headers";

/** Cabecera interna que marca una consulta mal codificada. Solo la fija esta guarda. */
export const GUARD_HEADER = "x-chiflete-guard";

/** Valor de {@link GUARD_HEADER} cuando la consulta de la API tiene una codificación no válida. */
export const BAD_QUERY = "bad-query";

/** Ruta de la API que responde 404 con el cuerpo del contrato (`src/app/api/[[...path]]/route.ts`). */
export const UNKNOWN_API_PATH = "/api/not-found";

/** Dice si un archivo, relativo a `.next/static`, existe en el build. */
export type StaticResources = (relativePath: string) => boolean;

/** Lo que la guarda necesita de la petición: un `IncomingMessage` de Node la cumple. */
export interface GuardedRequest {
  method?: string;
  url?: string;
  headers: Record<string, string | string[] | undefined>;
}

/** Lo que la guarda necesita de la respuesta: un `ServerResponse` de Node la cumple. */
export interface GuardedResponse {
  setHeader(name: string, value: string): unknown;
}

/** Métodos que se atienden en la página y en los recursos estáticos. */
const PAGE_METHODS = new Set(["GET", "HEAD"]);

/** Métodos que un Route Handler puede atender. */
const API_METHODS = new Set(["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"]);

/** Recursos estáticos e internos de Next.js. */
const INTERNAL_ROOT = "/_next";
const STATIC_RESOURCES = "/_next/static/";

/** Destino en forma absoluta: `esquema://autoridad/camino?consulta`. */
const ABSOLUTE_FORM = /^[a-z][a-z\d+.-]*:\/\//i;

/** Método que cada destino rechaza o, en la API, responde como no admitido o inexistente. */
const REJECTED_METHOD = "DELETE";

export function guard(
  request: GuardedRequest,
  resources: StaticResources = builtResources,
  response?: GuardedResponse,
): void {
  if (response !== undefined) protect(response);
  try {
    // Antes que nada: lo que el cliente envíe con este nombre no puede influir en lo que se decide.
    delete request.headers[GUARD_HEADER];

    if (typeof request.url !== "string") return;
    const url = target(request.url);
    const question = url.indexOf("?");
    const rawPath = question < 0 ? url : url.slice(0, question);
    const dotted = hasDotSegment(rawPath);
    const decided = dotted ? UNKNOWN_API_PATH : url;
    if (decided !== request.url) request.url = decided;
    const path = dotted ? UNKNOWN_API_PATH : rawPath;
    const query = dotted || question < 0 ? "" : url.slice(question + 1);
    const isApi = path === "/api" || path.startsWith("/api/");
    if (isApi && response !== undefined) fix(response, API_CACHE_CONTROL);
    // El método se juzga por el camino pedido, no por la ruta a la que se desvía.
    const requestedApi = rawPath === "/api" || rawPath.startsWith("/api/");

    const internal = path === INTERNAL_ROOT || path.startsWith(`${INTERNAL_ROOT}/`);
    // Solo `/_next/static/` se publica: lo demás no llega a Next.js con ningún método.
    if (internal && !path.startsWith(STATIC_RESOURCES)) request.url = UNKNOWN_API_PATH;

    if (!(requestedApi ? API_METHODS : PAGE_METHODS).has(request.method ?? "")) {
      request.method = REJECTED_METHOD;
      // Un recurso de Next.js con un método no admitido responde 500 con la respuesta propia de Next.js:
      // si existe lo responde la página (405) y, si no, una ruta que no se publica (404).
      if (internal) request.url = isBuiltResource(path, resources) ? "/" : UNKNOWN_API_PATH;
    }
    if (!isApi) return;

    if (path !== "/api" && (path.endsWith("/") || !isWellEncoded(path))) {
      request.url = UNKNOWN_API_PATH;
    } else if (!isWellEncoded(query.replace(/\+/g, " "))) {
      request.headers[GUARD_HEADER] = BAD_QUERY;
    }
  } catch (error) {
    report(error);
  }
}

/**
 * Pone las cabeceras de protección. Un fallo con una no impide las demás ni la decisión sobre la petición:
 * se registra sin datos y sigue (Principio IV).
 */
function protect(response: GuardedResponse): void {
  let headers;
  try {
    // Una respuesta que no es la de Node (el canal cambió) es un solo aviso, no uno por cabecera.
    if (typeof (response as Partial<GuardedResponse> | null)?.setHeader !== "function") {
      throw new TypeError("la respuesta no admite cabeceras");
    }
    headers = securityHeaders();
  } catch (error) {
    report(error);
    return;
  }
  for (const header of headers) fix(response, header);
}

/** Fija una cabecera. Un fallo se registra sin datos de la petición y no impide nada más (Principio IV). */
function fix(response: GuardedResponse, { key, value }: { key: string; value: string }): void {
  try {
    response.setHeader(key, value);
  } catch (error) {
    report(error);
  }
}

/**
 * El destino como camino y consulta. Un destino que no empieza por `/` (`*`, `host:80`) no es un camino de
 * esta aplicación: va a la ruta 404. Uno en forma absoluta se reduce a su camino y consulta, porque Next.js
 * lo redirigiría a la misma URL.
 */
function target(url: string): string {
  if (url.startsWith("/")) return url;
  if (!ABSOLUTE_FORM.test(url)) return UNKNOWN_API_PATH;
  try {
    const parsed = new URL(url);
    return `${parsed.pathname}${parsed.search}`;
  } catch {
    return UNKNOWN_API_PATH;
  }
}

/** Un segmento del camino es `.` o `..`, escrito tal cual o con `%2e` en mayúsculas o minúsculas. */
function hasDotSegment(path: string): boolean {
  return path.split("/").some((segment) => {
    const plain = segment.replace(/%2e/gi, ".");
    return plain === "." || plain === "..";
  });
}

function isBuiltResource(path: string, resources: StaticResources): boolean {
  if (!path.startsWith(STATIC_RESOURCES)) return false;
  const relative = path.slice(STATIC_RESOURCES.length);
  return resources(relative) || (isWellEncoded(relative) && resources(decodeURIComponent(relative)));
}

/**
 * Los archivos de `directory`, por su camino relativo con `/`. Se recorren una vez, la primera vez que se
 * consultan; la búsqueda es en esa lista y nunca construye un camino del disco con lo que envía el cliente.
 * Si el directorio no se puede leer, nada existe.
 */
export function staticResources(directory: string): StaticResources {
  let files: Set<string> | undefined;
  return (relativePath) => (files ??= list(directory)).has(relativePath);
}

function list(directory: string): Set<string> {
  const found = new Set<string>();
  try {
    const walk = (current: string, prefix: string): void => {
      for (const entry of readdirSync(current, { withFileTypes: true })) {
        if (entry.isDirectory()) walk(join(current, entry.name), `${prefix}${entry.name}/`);
        else found.add(`${prefix}${entry.name}`);
      }
    };
    walk(directory, "");
  } catch {
    // Sin directorio legible, nada de lo que se pregunte existe.
  }
  return found;
}

let build: StaticResources | undefined;

/** Los recursos de `.next/static` del servidor en marcha (el directorio de trabajo del servidor standalone). */
function builtResources(relativePath: string): boolean {
  build ??= staticResources(join(process.cwd(), ".next", "static"));
  return build(relativePath);
}

/** Cada `%` lleva dos dígitos hexadecimales y los bytes resultantes son UTF-8 válido. */
function isWellEncoded(text: string): boolean {
  try {
    decodeURIComponent(text);
    return true;
  } catch {
    return false;
  }
}

/** Una línea estructurada: el tipo del fallo y nada de la petición (Principio IV). */
function report(error: unknown): void {
  try {
    console.error(
      JSON.stringify({
        "@timestamp": new Date().toISOString(),
        "log.level": "ERROR",
        event: "REQUEST_GUARD_FAILED",
        errorType: error instanceof Error ? error.name : typeof error,
      }),
    );
  } catch {
    // Ni siquiera se puede registrar: la petición sigue su curso.
  }
}
