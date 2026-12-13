/**
 * Respuestas propias de los Route Handlers, con el cuerpo de error del contrato (005, FR-028): el
 * rechazo de una petición incorrecta, la ruta que no se publica (404) y el método que no se admite (405)
 * son lo que este componente decide por sí mismo, sin llamar al backend. Todas llevan
 * `{"code":"INVALID_REQUEST"}` y nada de la petición.
 */

import type { components } from "@/lib/api-types";

type ErrorBody = components["schemas"]["Error"];

const ERROR_BODY = JSON.stringify({ code: "INVALID_REQUEST" } satisfies ErrorBody);

/** Métodos que anuncian las operaciones de lectura (005, FR-027): HEAD acompaña a GET. */
export const READ_ALLOW = "GET, HEAD, OPTIONS";

/** Métodos que anuncia la operación de ubicación. */
export const LOCATION_ALLOW = "OPTIONS, POST";

function contractResponse(status: 404 | 405, allow?: string): Response {
  const headers = new Headers({ "content-type": "application/json" });
  if (allow !== undefined) headers.set("allow", allow);
  return new Response(ERROR_BODY, { status, headers });
}

/** Ruta de la API que no se publica: 404 con cualquier método, también OPTIONS (FR-027, FR-080). */
export function notFound(): Response {
  return contractResponse(404);
}

/** Método que la ruta no admite, con los que sí admite (FR-027). */
function methodNotAllowed(allow: string): Response {
  return contractResponse(405, allow);
}

/** OPTIONS de una ruta publicada: lo que admite y nada más (FR-027). */
function preflight(allow: string): Response {
  return new Response(null, { status: 204, headers: { allow } });
}

/**
 * Los métodos que una operación de lectura no admite, para exportarlos desde su `route.ts`:
 * `export const { POST, PUT, PATCH, DELETE, OPTIONS } = readOperationMethods()`. Se exportan para que
 * Next.js no anuncie en su OPTIONS automático los que solo existen para rechazarlos (research R6).
 */
export function readOperationMethods() {
  const reject = () => methodNotAllowed(READ_ALLOW);
  return { POST: reject, PUT: reject, PATCH: reject, DELETE: reject, OPTIONS: () => preflight(READ_ALLOW) };
}

/** Lo mismo para la operación de ubicación, que solo admite POST (HEAD, que no tiene, cae en el GET rechazado). */
export function locationOperationMethods() {
  const reject = () => methodNotAllowed(LOCATION_ALLOW);
  return { GET: reject, PUT: reject, PATCH: reject, DELETE: reject, OPTIONS: () => preflight(LOCATION_ALLOW) };
}

/**
 * Los métodos de una ruta de la API que no se publica, salvo GET, que la ruta declara aparte (`src/app/api/[[...path]]/route.ts`): todos responden 404, también OPTIONS.
 */
export function unknownRouteMethods() {
  return { POST: notFound, PUT: notFound, PATCH: notFound, DELETE: notFound, OPTIONS: notFound };
}

/** Estados con los que un Route Handler rechaza una petición mal formada: forma (400), tamaño (413) y tipo (415). */
export type RejectionStatus = 400 | 413 | 415;

/**
 * Tiempo que se deja al cliente para leer un rechazo por contenido antes de cortar la conexión.
 * Cortar en el mismo instante en que se termina de responder hace que un cliente que sigue enviando
 * reciba un reinicio de la conexión que le descarta lo que aún no leyó, y vea una respuesta
 * incompleta (cierre con espera, RFC 9112, 9.6). Medido contra el servidor compilado: sin espera,
 * entre el 15 y el 40 % de los clientes que ofrecían 300 MB perdían el cuerpo; con el margen, ninguno en
 * 1 600 intentos con 8 clientes simultáneos (es un cierre con espera, no una garantía).
 */
export const CLOSE_GRACE_MS = 50;

/**
 * Rechazo de una petición, con el cuerpo de error del contrato.
 *
 * 413 y 415 se deciden sin leer el contenido (o sin leerlo entero): el cliente podría seguir enviando.
 * Llevan `Connection: close`, de modo que el servidor corta al responder en lugar de recibir lo que
 * queda (FR-021, SC-005), y terminan de entregarse tras `CLOSE_GRACE_MS`. El 400 se responde con el
 * contenido ya leído y no necesita nada de esto.
 *
 * `onDelivered` se llama una vez, en el turno siguiente a que el consumidor tomó el cuerpo JSON de la
 * respuesta; el cierre llega `CLOSE_GRACE_MS` después. Sirve para soltar el contenido de la petición
 * (cancelar su lectura) cuando ya no hace falta, pero no antes: Next.js escribe la respuesta después de que el
 * Route Handler vuelve, y cancelar la lectura antes de que se escriba hace fallar el siguiente trozo
 * que llega y deja al cliente con la cabecera y sin el cuerpo. Tampoco se llama en el mismo instante
 * del cierre: así el final de la respuesta no compite con la cancelación.
 */
export function rejection(status: RejectionStatus, onDelivered?: () => void): Response {
  const body: ErrorBody = { code: "INVALID_REQUEST" };
  const bytes = new TextEncoder().encode(JSON.stringify(body));
  const headers = new Headers({ "content-type": "application/json" });
  if (status === 400) return new Response(bytes, { status, headers });

  headers.set("connection", "close");
  let sent = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const stream = new ReadableStream<Uint8Array>({
    pull(controller) {
      if (!sent) {
        sent = true;
        controller.enqueue(bytes);
        return;
      }
      // Segunda petición del consumidor: ya tomó el cuerpo JSON. En el siguiente turno, cuando Next.js
      // ya lo escribió en la conexión, se suelta el contenido de la petición; el cierre espera el margen.
      if (onDelivered !== undefined) setTimeout(onDelivered, 0);
      return new Promise<void>((resolve) => {
        timer = setTimeout(() => {
          controller.close();
          resolve();
        }, CLOSE_GRACE_MS);
      });
    },
    cancel() {
      clearTimeout(timer);
    },
  });
  return new Response(stream, { status, headers });
}
