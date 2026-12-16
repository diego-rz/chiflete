import { subscribe } from "node:diagnostics_channel";
import type { IncomingMessage, ServerResponse } from "node:http";
import { guard } from "./lib/request-guard";

/**
 * Conecta la guarda con el canal `http.server.request.start` de Node, que entrega cada petición antes de que
 * Next.js la procese (005, research R6, ADR 0006). Node documenta los canales HTTP como experimentales: si
 * dejara de emitir, el servidor seguiría atendiendo sin la guarda. Por eso la salud del contenedor y el paso 6 de
 * `quickstart.md` comprueban que actúa.
 */

const STARTED = Symbol.for("chiflete.requestGuard");

export function start(): void {
  const registry = globalThis as { [STARTED]?: boolean };
  // `register` puede ejecutarse más de una vez en el mismo proceso (recarga en desarrollo).
  if (registry[STARTED] === true) return;
  registry[STARTED] = true;
  subscribe("http.server.request.start", (message) => {
    // Una excepción aquí se reenvía como no capturada y tumbaría el proceso: se mira sin suponer nada.
    const delivered = typeof message === "object" && message !== null ? (message as { request?: unknown; response?: unknown }) : {};
    guard(delivered.request as IncomingMessage, undefined, delivered.response as ServerResponse | undefined);
  });
}
