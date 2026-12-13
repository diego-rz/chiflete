import { execFile, spawn, type ChildProcess } from "node:child_process";
import { createServer } from "node:net";
import { resolve } from "node:path";
import { promisify } from "node:util";

const run = promisify(execFile);

/**
 * Una instancia propia del servidor compilado (el mismo `server.js` de la imagen), para las pruebas que
 * necesitan lo que la instancia compartida no da: leer lo que escribe en su salida y medir la memoria
 * de su proceso (005, US3). Se levanta en un puerto libre y contra el backend simulado.
 *
 * Solo se detiene el proceso que se levantó aquí.
 */
export class OwnServer {
  private readonly lines: string[] = [];

  private constructor(
    private readonly child: ChildProcess,
    readonly port: number,
  ) {
    const collect = (data: Buffer) => this.lines.push(...data.toString("utf8").split("\n").filter((line) => line !== ""));
    child.stdout?.on("data", collect);
    child.stderr?.on("data", collect);
  }

  /** Levanta el servidor y espera a que atienda la página. */
  static async start(): Promise<OwnServer> {
    const port = await freePort();
    const child = spawn(process.execPath, [resolve(process.cwd(), ".next/standalone/server.js")], {
      cwd: process.cwd(),
      env: {
        ...process.env,
        PORT: String(port),
        HOSTNAME: "127.0.0.1",
        BACKEND_URL: "http://127.0.0.1:4010",
      },
      stdio: ["ignore", "pipe", "pipe"],
    });
    const server = new OwnServer(child, port);
    const deadline = Date.now() + 60_000;
    for (;;) {
      if (child.exitCode !== null) throw new Error(`El servidor propio terminó al arrancar:\n${server.output()}`);
      try {
        const response = await fetch(`http://127.0.0.1:${port}/`);
        await response.arrayBuffer();
        if (response.ok) return server;
      } catch {
        // Todavía no atiende.
      }
      if (Date.now() > deadline) {
        await server.stop();
        throw new Error(`El servidor propio no arrancó en 60 s:\n${server.output()}`);
      }
      await new Promise((r) => setTimeout(r, 100));
    }
  }

  /** Lo que escribió el servidor hasta ahora (salida y error), una línea por elemento. */
  output(): string[] {
    return [...this.lines];
  }

  /** Memoria residente, en KiB, del proceso y de sus descendientes (`ps -o rss=`). */
  async residentKiB(): Promise<number> {
    const pid = this.child.pid;
    if (pid === undefined) return 0;
    const { stdout } = await run("ps", ["-eo", "pid=,ppid=,rss="]);
    const rows = stdout
      .split("\n")
      .map((line) => line.trim().split(/\s+/).map(Number))
      .filter((row) => row.length === 3 && row.every((n) => !Number.isNaN(n)));
    const family = new Set<number>([pid]);
    for (let grew = true; grew; ) {
      grew = false;
      for (const [id, parent] of rows) {
        if (id !== undefined && parent !== undefined && family.has(parent) && !family.has(id)) {
          family.add(id);
          grew = true;
        }
      }
    }
    return rows.filter(([id]) => id !== undefined && family.has(id)).reduce((total, [, , rss]) => total + (rss ?? 0), 0);
  }

  async stop(): Promise<void> {
    if (this.child.exitCode !== null) return;
    const exited = new Promise<void>((done) => this.child.once("exit", () => done()));
    this.child.kill("SIGTERM");
    const forced = setTimeout(() => this.child.kill("SIGKILL"), 5000);
    await exited;
    clearTimeout(forced);
  }
}

function freePort(): Promise<number> {
  return new Promise((resolvePort, reject) => {
    const probe = createServer();
    probe.once("error", reject);
    probe.listen(0, "127.0.0.1", () => {
      const address = probe.address();
      const port = typeof address === "object" && address !== null ? address.port : 0;
      probe.close(() => resolvePort(port));
    });
  });
}
