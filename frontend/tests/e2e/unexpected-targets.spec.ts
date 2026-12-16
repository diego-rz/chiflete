import { existsSync, rmSync } from "node:fs";
import { resolve } from "node:path";
import { expect, test } from "@playwright/test";
import { OwnServer } from "./own-server";
import { head, RawConnection, type RawResponse } from "./raw-http";

/**
 * Destinos de petición que no son un camino y recursos internos inexistentes (005, US3, FR-027, FR-030,
 * FR-080), con sockets contra el build: ningún destino produce un 5xx ni un error en el registro, una URL
 * absoluta no se redirige a sí misma y, con un método no admitido, lo que no existe da 404 antes que 405.
 * Un servidor propio permite leer lo que registra.
 */

test.describe.configure({ mode: "serial" });

let server: OwnServer;

/** Donde el optimizador de imágenes de Next.js crearía su caché: con el sistema de archivos en solo lectura, fallaría. */
const IMAGE_CACHE = resolve(process.cwd(), ".next/standalone/.next/cache");

test.beforeAll(async () => {
  rmSync(IMAGE_CACHE, { recursive: true, force: true });
  server = await OwnServer.start();
});

test.afterAll(async () => {
  await server.stop();
});

async function send(method: string, target: string): Promise<RawResponse> {
  const connection = await RawConnection.open(server.port);
  try {
    connection.write(head(method, target, []));
    const response = await connection.response(10_000, { noBody: method === "HEAD" });
    expect(response, `${method} ${target}: llegó una respuesta`).not.toBeNull();
    return response as RawResponse;
  } finally {
    await connection.close();
  }
}

/** El primer recurso estático (script o estilo) que enlaza la página. */
async function staticAsset(): Promise<string> {
  const page = await send("GET", "/");
  const found = /\/_next\/static\/[^"'\s\\]+\.(?:js|css)/.exec(page.body);
  expect(found, "la página enlaza algún recurso estático").not.toBeNull();
  return (found as RegExpExecArray)[0];
}

const METHODS = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND"];

for (const method of METHODS) {
  test(`${method} * da 404, sin 5xx (005, FR-027, FR-030)`, async () => {
    const response = await send(method, "*");

    expect(response.status, response.body).toBe(404);
  });
}

test("un destino que el servidor de Node ya rechaza por su cuenta no produce un 5xx (005, FR-027, FR-030)", async () => {
  // El analizador HTTP de Node corta antes de que la aplicación vea la petición: es un 400 sin cuerpo.
  for (const target of ["host:80", "api/cities", "x"]) {
    const response = await send("GET", target);

    expect([400, 404], target).toContain(response.status);
  }
});

test("una URL absoluta se trata como su camino y no se redirige a sí misma (005, FR-027)", async () => {
  const cases: [string, string, number][] = [
    ["GET", "http://localhost/api/zqm/", 404],
    ["GET", "http://localhost/api/%ZZ", 404],
    ["GET", "http://localhost/api/cities?query=%ZZ", 400],
    ["POST", "http://localhost/", 405],
    ["PUT", "http://localhost/api/zqm", 404],
    ["GET", "http://localhost/", 200],
    ["GET", "http://localhost/nope", 404],
  ];

  for (const [method, target, status] of cases) {
    const response = await send(method, target);

    expect(response.status, `${method} ${target}`).toBe(status);
    expect(response.headers["location"], `${method} ${target}`).toBeUndefined();
  }
});

for (const method of ["POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND"]) {
  test(`${method} en un recurso interno que no existe da 404 antes que 405 (005, FR-080)`, async () => {
    for (const target of [
      "/_next/static/chunks/zqm-inexistente.js",
      "/_next/static/zqm/",
      "/_next/static/",
      "/_next/static/chunks/../chunks/zqm.js",
      "/_next/image?url=%2Fa.png",
      "/_next/data/zqm.json",
    ]) {
      const response = await send(method, target);

      expect(response.status, `${method} ${target}`).toBe(404);
    }
  });

  test(`${method} en un recurso estático que existe da 405 (005, FR-027, FR-080)`, async () => {
    const response = await send(method, await staticAsset());

    expect(response.status, response.body).toBe(405);
  });
}

for (const method of ["GET", "HEAD"]) {
  test(`${method} en una ruta interna de /_next/ que no se publica da 404 sin llegar a Next.js (005, FR-027, FR-030)`, async () => {
    for (const target of [
      "/_next/image",
      "/_next/image?url=%2Ffavicon.ico&w=64&q=75",
      "/_next/image?url=https%3A%2F%2Fexample.org%2Fa.png&w=64&q=75",
      "/_next/data/zqm/index.json",
      "/_next/webpack-hmr",
      "/_next/",
      "/_next/otra",
    ]) {
      const response = await send(method, target);

      expect(response.status, `${method} ${target}`).toBe(404);
      expect(response.headers["location"], `${method} ${target}`).toBeUndefined();
    }
    // El optimizador de imágenes crea su caché al atender una petición: si no existe, no se llegó a él. Con el
    // sistema de archivos en solo lectura de la imagen, esa creación falla y deja una línea de error.
    expect(existsSync(IMAGE_CACHE), "no se creó la caché de imágenes").toBe(false);
    expect(server.output().filter((line) => /error|unhandledRejection|ENOENT|EROFS/i.test(line))).toEqual([]);
  });
}

test("un camino con segmentos de punto da 404 con no-store, también con una consulta mal codificada (005, FR-027, FR-079)", async () => {
  for (const target of [
    "/x/../api/cities?query=c%ZZor",
    "/x/../api/cities/",
    "/x/%2e%2e/api/cities?query=c%ZZor",
    "/api/../api/cities",
    "/x/./api/cities",
  ]) {
    for (const method of ["GET", "HEAD"]) {
      const response = await send(method, target);

      expect(response.status, `${method} ${target}`).toBe(404);
      expect(response.headers["cache-control"], `${method} ${target}`).toBe("no-store");
      expect(response.headers["location"], `${method} ${target}`).toBeUndefined();
    }
  }
});

test("nada de lo anterior se registra como error (005, FR-030)", async () => {
  const errors = server.output().filter((line) => /error|invalid url/i.test(line));

  expect(errors).toEqual([]);
});
