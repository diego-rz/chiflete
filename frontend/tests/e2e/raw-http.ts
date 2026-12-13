import { connect, type Socket } from "node:net";

/**
 * Cliente HTTP/1.1 mínimo sobre `node:net`, para las pruebas E2E que necesitan lo que `fetch` y el
 * navegador no dejan hacer: declarar un tamaño y no enviarlo, enviar por partes sin tamaño o enviar
 * cientos de MB sin tenerlos en memoria (005, US2). Una conexión por petición (`Connection: close`).
 * No deja nada abierto: `close()` destruye el socket y espera al que escribe.
 */

export interface RawResponse {
  status: number;
  /** Una entrada por nombre (en minúsculas); si se repite, los valores van unidos con ", " (RFC 9110). */
  headers: Record<string, string>;
  /** Todas las cabeceras tal como llegaron, una entrada por línea y en orden: las repetidas no se funden. */
  headerList: { name: string; value: string }[];
  body: string;
  /** Milisegundos desde que se abrió la conexión hasta que la respuesta estuvo completa. */
  elapsedMs: number;
  /**
   * `false` si el cuerpo por partes llegó sin su terminador (`0\r\n\r\n`): solo ocurre cuando se
   * pide tolerarlo con `allowUnterminated` y la conexión se cerró antes.
   */
  terminated: boolean;
}

export interface Streamed {
  /** La respuesta, o `null` si no llegó a tiempo. */
  response: RawResponse | null;
  /** Bytes de contenido que el cliente logró entregar al sistema operativo. */
  bytesWritten: number;
  /** Se envió todo lo ofrecido. */
  completed: boolean;
  /** Milisegundos desde que se abrió la conexión hasta que se terminó de enviar, o `null` si no se terminó. */
  sendFinishedMs: number | null;
}

const PIECE = 64 * 1024;

export function head(method: string, path: string, headers: string[], keepAlive = false): string {
  const connection = keepAlive ? "Connection: keep-alive" : "Connection: close";
  return [`${method} ${path} HTTP/1.1`, "Host: localhost", connection, ...headers, "", ""].join("\r\n");
}

/** Un JSON válido seguido de espacios hasta ocupar exactamente `size` bytes. */
export function padded(json: string, size: number): string {
  return json + " ".repeat(size - Buffer.byteLength(json));
}

export class RawConnection {
  private chunks: Buffer[] = [];
  private closed = false;
  private readonly opened = performance.now();
  private readonly waiters: (() => void)[] = [];

  private constructor(private readonly socket: Socket) {
    socket.on("data", (data: Buffer) => {
      this.chunks.push(data);
      this.notify();
    });
    socket.on("close", () => {
      this.closed = true;
      this.notify();
    });
    // El servidor puede cortar la conexión mientras se escribe: es lo que se quiere comprobar.
    socket.on("error", () => undefined);
  }

  static open(port: number): Promise<RawConnection> {
    return new Promise((resolve, reject) => {
      const socket = connect({ host: "127.0.0.1", port });
      socket.setNoDelay(true);
      socket.once("error", reject);
      socket.once("connect", () => {
        socket.off("error", reject);
        resolve(new RawConnection(socket));
      });
    });
  }

  write(data: string | Buffer): void {
    this.socket.write(data);
  }

  /**
   * La respuesta completa, o `null` si no llegó en `timeoutMs`.
   *
   * Con `allowUnterminated`, una respuesta por partes cuyas partes con datos llegaron enteras, pero
   * sin el terminador final, también vale si la conexión se cerró antes de que llegara. Es lo que
   * pasa cuando el servidor responde y corta la conexión con contenido sin leer: el cierre puede
   * adelantarse a la última parte, aunque el estado y el cuerpo ya estén recibidos. Una parte
   * cortada por la mitad o la ausencia de cuerpo siguen siendo un fallo.
   *
   * Con `noBody`, la respuesta termina con las cabeceras, aunque declare un tamaño: es la de un `HEAD`.
   */
  async response(
    timeoutMs: number,
    options: { allowUnterminated?: boolean; noBody?: boolean } = {},
  ): Promise<RawResponse | null> {
    const deadline = performance.now() + timeoutMs;
    for (;;) {
      const parsed = this.parse(options.allowUnterminated === true, options.noBody === true);
      if (parsed !== null) return parsed;
      if (this.closed || performance.now() >= deadline) return null;
      await this.changed(deadline - performance.now());
    }
  }

  /**
   * Envía la cabecera y `offered` bytes de contenido en flujo, generados a medida que se escriben (sin
   * reservarlos en memoria): `prefix` y espacios hasta completar cada trozo de 64 KiB. Lee la
   * respuesta a la vez; una vez recibida, deja `graceMs` para que el servidor corte lo que siga
   * llegando y, pasado ese tiempo, cierra la conexión.
   */
  async stream(options: {
    head: string;
    chunked: boolean;
    offered: number;
    prefix: string;
    waitMs: number;
    graceMs: number;
  }): Promise<Streamed> {
    const { chunked, offered } = options;
    const first = Buffer.alloc(PIECE, 0x20);
    first.write(options.prefix);
    const blank = Buffer.alloc(PIECE, 0x20);
    this.socket.write(options.head);
    const headBytes = Buffer.byteLength(options.head);
    let completed = false;
    let sendFinishedMs: number | null = null;

    const writer = (async () => {
      let remaining = offered;
      let first_ = true;
      while (remaining > 0 && !this.socket.destroyed) {
        const size = Math.min(PIECE, remaining);
        const piece = (first_ ? first : blank).subarray(0, size);
        first_ = false;
        if (chunked) this.socket.write(`${size.toString(16)}\r\n`);
        const flowing = this.socket.write(piece);
        if (chunked) this.socket.write("\r\n");
        remaining -= size;
        if (!flowing) await this.drained();
      }
      if (remaining === 0 && !this.socket.destroyed) {
        if (chunked) this.socket.write("0\r\n\r\n");
        completed = true;
        sendFinishedMs = performance.now() - this.opened;
      }
    })();

    // El servidor responde con contenido sin leer y corta la conexión: se tolera que falte el terminador.
    const response = await this.response(options.waitMs, { allowUnterminated: true });
    await Promise.race([writer, new Promise<void>((resolve) => setTimeout(resolve, options.graceMs))]);
    const bytesWritten = Math.max(0, this.socket.bytesWritten - headBytes);
    const finished = completed;
    const finishedAt: number | null = sendFinishedMs;
    await this.close();
    await writer;
    return { response, bytesWritten, completed: finished, sendFinishedMs: finishedAt };
  }

  async close(): Promise<void> {
    if (!this.socket.destroyed) this.socket.destroy();
    if (!this.closed) await this.changed(2000);
  }

  // ---- Internos ----

  private drained(): Promise<void> {
    return new Promise((resolve) => {
      // Solo el vaciado o el cierre: el resto de eventos no pueden liberar el búfer, o el contenido se acumularía.
      // El que no ocurre se retira: con cientos de vaciados, los oyentes pendientes se acumularían.
      const done = () => {
        this.socket.off("drain", done);
        this.socket.off("close", done);
        resolve();
      };
      this.socket.on("drain", done);
      this.socket.on("close", done);
    });
  }

  private changed(timeoutMs: number): Promise<void> {
    return new Promise((resolve) => {
      const timer = setTimeout(resolve, Math.max(0, timeoutMs));
      this.waiters.push(() => {
        clearTimeout(timer);
        resolve();
      });
    });
  }

  private notify(): void {
    for (const waiter of this.waiters.splice(0)) waiter();
  }

  /** Analiza lo recibido: `null` mientras la respuesta no esté completa. */
  private parse(allowUnterminated: boolean, noBody = false): RawResponse | null {
    const data = Buffer.concat(this.chunks);
    const end = data.indexOf("\r\n\r\n");
    if (end < 0) return null;
    const lines = data.subarray(0, end).toString("latin1").split("\r\n");
    const status = Number((lines[0] ?? "").split(" ")[1]);
    const headerList = lines.slice(1).map((line) => {
      const colon = line.indexOf(":");
      return { name: line.slice(0, colon).trim().toLowerCase(), value: line.slice(colon + 1).trim() };
    });
    const headers: Record<string, string> = {};
    for (const { name, value } of headerList) {
      headers[name] = name in headers ? `${headers[name]}, ${value}` : value;
    }
    const rest = data.subarray(end + 4);
    let body: Buffer | null = null;
    let terminated = true;
    if (noBody) {
      body = Buffer.alloc(0);
    } else if (headers["content-length"] !== undefined) {
      const length = Number(headers["content-length"]);
      if (rest.length >= length) body = rest.subarray(0, length);
    } else if ((headers["transfer-encoding"] ?? "").toLowerCase().includes("chunked")) {
      body = decodeChunked(rest, false);
      if (body === null && allowUnterminated && this.closed) {
        body = decodeChunked(rest, true);
        terminated = false;
      }
      // Sin tolerancia, un cuerpo por partes incompleto nunca vale: ni siquiera con la conexión cerrada.
      if (body === null) return this.closed && !allowUnterminated ? this.truncated(status, headers, headerList, rest) : null;
    } else if (this.closed || status === 204 || status === 304) {
      body = rest;
    }
    if (body === null && this.closed) body = rest;
    if (body === null) return null;
    return {
      status,
      headers,
      headerList,
      body: body.toString("utf8"),
      elapsedMs: performance.now() - this.opened,
      terminated,
    };
  }

  /** Lo recibido de una respuesta que se cortó: se entrega tal cual para que la prueba falle con ello a la vista. */
  private truncated(
    status: number,
    headers: Record<string, string>,
    headerList: { name: string; value: string }[],
    rest: Buffer,
  ): RawResponse {
    return {
      status,
      headers,
      headerList,
      body: rest.toString("utf8"),
      elapsedMs: performance.now() - this.opened,
      terminated: false,
    };
  }
}

/**
 * El cuerpo de una respuesta por partes, o `null` si todavía no llegó la parte final.
 *
 * Con `untilCut`, también vale el cuerpo al que solo le falta el terminador: se devuelven las partes
 * con datos que llegaron enteros, siempre que haya al menos una. Una parte cortada por la mitad
 * no se cuenta.
 */
function decodeChunked(data: Buffer, untilCut: boolean): Buffer | null {
  const parts: Buffer[] = [];
  let at = 0;
  for (;;) {
    const lineEnd = data.indexOf("\r\n", at);
    if (lineEnd < 0) return untilCut && parts.length > 0 ? Buffer.concat(parts) : null;
    const size = Number.parseInt(data.subarray(at, lineEnd).toString("latin1").split(";")[0] ?? "", 16);
    if (Number.isNaN(size)) return null;
    if (size === 0) return Buffer.concat(parts);
    const start = lineEnd + 2;
    if (data.length < start + size + 2) {
      if (!untilCut || data.length < start + size) return untilCut && parts.length > 0 ? Buffer.concat(parts) : null;
      // Los datos de la parte llegaron enteros y solo falta su `\r\n` final.
      parts.push(data.subarray(start, start + size));
      return Buffer.concat(parts);
    }
    parts.push(data.subarray(start, start + size));
    at = start + size + 2;
  }
}

/** Peticiones que recibió el backend simulado cuya clave empieza por `prefix` (tests/e2e/mock-backend.mts). */
export async function receivedByMockBackend(prefix: string): Promise<number> {
  const response = await fetch("http://127.0.0.1:4010/__stats");
  const { received } = (await response.json()) as { received: Record<string, number> };
  return Object.entries(received)
    .filter(([key]) => key.startsWith(prefix))
    .reduce((total, [, n]) => total + n, 0);
}

/** Todas las claves de lo que recibió el backend simulado, con su cuenta (tests/e2e/mock-backend.mts). */
export async function mockBackendKeys(): Promise<Record<string, number>> {
  const response = await fetch("http://127.0.0.1:4010/__stats");
  const { received } = (await response.json()) as { received: Record<string, number> };
  return received;
}
