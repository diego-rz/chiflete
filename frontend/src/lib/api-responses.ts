/**
 * Respuestas propias de los Route Handlers, con el cuerpo de error del contrato (005, FR-028).
 *
 * Hoy solo el rechazo de una petición incorrecta: la única razón que este componente decide por sí
 * mismo, sin llamar al backend. Todas llevan `{"code":"INVALID_REQUEST"}` y nada de la petición.
 */

import type { components } from "@/lib/api-types";

type ErrorBody = components["schemas"]["Error"];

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
