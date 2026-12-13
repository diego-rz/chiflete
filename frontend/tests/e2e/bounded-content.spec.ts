import { expect, test } from "@playwright/test";
import type { components } from "../../src/lib/api-types";
import { head, padded, RawConnection, type RawResponse, receivedByMockBackend, type Streamed } from "./raw-http";

/**
 * Contenido acotado de `POST /api/nearest-city` (005, US2), con sockets contra el build y el backend
 * simulado: la operación acepta JSON de 1024 bytes como máximo (FR-020), rechaza con 413 sin esperar
 * el contenido, se declare o no el tamaño (FR-021), y con 415 todo lo que no se declare como JSON
 * (FR-022). Una petición rechazada no llega al backend (FR-026) y lleva el cuerpo de error del
 * contrato (FR-028).
 *
 * Para saber si algo llegó al backend, los contenidos rechazados llevan una ubicación que ninguna otra
 * prueba usa (7,77; 8,88): el backend simulado cuenta lo recibido por ubicación. Los contenidos que no
 * llegan a tener ubicación, por su parte, solo podrían reenviarse sin ella ("undefined,undefined").
 */

const PATH = "/api/nearest-city";
const CORDOBA = '{"latitude":-31.42,"longitude":-64.18}';
const SENTINEL = '{"latitude":7.77,"longitude":8.88}';
const SENTINEL_KEY = "POST /api/v1/nearest-city 7.77,8.88";
const WITHOUT_LOCATION_KEY = "POST /api/v1/nearest-city undefined,undefined";
const LIMIT = 1024;
const MIB = 1024 * 1024;
const OFFERED = 300 * MIB;
/**
 * Lo que puede haber entregado el cliente cuando el servidor corta: lo que absorben los búferes de
 * los dos extremos (en las pruebas con el servidor de referencia, entre 3 y 12 MB). Una quinta parte
 * de lo ofrecido: un servidor que leyera todo o no se detuviera la superaría en segundos.
 */
const BOUNDED = 64 * MIB;
const invalidRequest = { code: "INVALID_REQUEST" } satisfies components["schemas"]["Error"];

const JSON_TYPE = "Content-Type: application/json";

function portOf(baseURL: string | undefined): number {
  return Number(new URL(baseURL ?? "http://127.0.0.1:3100").port);
}

/** Cuánto recibió el backend simulado de lo que estas pruebas rechazan; se compara antes y después. */
async function backendTotal(): Promise<number> {
  return (await receivedByMockBackend(SENTINEL_KEY)) + (await receivedByMockBackend(WITHOUT_LOCATION_KEY));
}

/** Abre una conexión, envía la cabecera y el contenido dados y lee la respuesta. */
async function exchange(
  port: number,
  headers: string[],
  body: string | Buffer,
  timeoutMs = 5000,
): Promise<RawResponse> {
  const connection = await RawConnection.open(port);
  try {
    connection.write(head("POST", PATH, headers));
    if (body.length > 0) connection.write(body);
    const response = await connection.response(timeoutMs);
    expect(response, `la respuesta llegó en ${timeoutMs} ms`).not.toBeNull();
    return response as RawResponse;
  } finally {
    await connection.close();
  }
}

/** Por partes, sin tamaño declarado, en tres trozos. */
async function exchangeChunked(port: number, headers: string[], body: string): Promise<RawResponse> {
  const connection = await RawConnection.open(port);
  try {
    connection.write(head("POST", PATH, [...headers, "Transfer-Encoding: chunked"]));
    const third = Math.ceil(body.length / 3);
    for (const piece of [body.slice(0, third), body.slice(third, 2 * third), body.slice(2 * third)]) {
      connection.write(`${Buffer.byteLength(piece).toString(16)}\r\n${piece}\r\n`);
    }
    connection.write("0\r\n\r\n");
    const response = await connection.response(5000);
    expect(response, "la respuesta llegó").not.toBeNull();
    return response as RawResponse;
  } finally {
    await connection.close();
  }
}

function expectRejection(response: RawResponse, status: 413 | 415) {
  expect(response.status, response.body).toBe(status);
  expect(response.headers["content-type"]).toContain("application/json");
  expect(JSON.parse(response.body)).toEqual(invalidRequest);
}

/**
 * El rechazo de un contenido que se siguió enviando mientras el servidor respondía. Exige lo mismo
 * que `expectRejection` (estado exacto, tipo y cuerpo `INVALID_REQUEST` completo y legible), pero
 * tolera que falte el terminador del cuerpo por partes (`0\r\n\r\n`): el servidor escribe esa última
 * parte justo antes de cerrar la conexión con datos sin leer, y a veces el cierre llega al cliente
 * antes que ella. Los casos de contenido pequeño no toleran nada: exigen la respuesta entera.
 */
function expectRejectionAfterCut(streamed: Streamed, status: 413 | 415) {
  expect(streamed.response, "la respuesta llega sin esperar los 300 MB").not.toBeNull();
  const response = streamed.response as RawResponse;
  expect(response.body, "un JSON ausente o cortado no vale").not.toBe("");
  expectRejection(response, status);
}

function expectAccepted(response: RawResponse) {
  expect(response.status, response.body).toBe(200);
  expect(JSON.parse(response.body)).toMatchObject({ city: { name: "Córdoba" }, distance: 1.7 });
}

// ---- En el límite: 1024 bytes se aceptan (FR-020) ----

test.describe("1024 bytes", () => {
  test("con espacios al final y el tamaño declarado se aceptan (005, FR-020)", async ({ baseURL }) => {
    const body = padded(CORDOBA, LIMIT);
    expect(Buffer.byteLength(body)).toBe(LIMIT);

    expectAccepted(await exchange(portOf(baseURL), [JSON_TYPE, `Content-Length: ${LIMIT}`], body));
  });

  test("con espacios al principio y el tamaño declarado se aceptan (005, FR-020)", async ({ baseURL }) => {
    const body = " ".repeat(LIMIT - CORDOBA.length) + CORDOBA;

    expectAccepted(await exchange(portOf(baseURL), [JSON_TYPE, `Content-Length: ${LIMIT}`], body));
  });

  test("por partes, sin tamaño declarado, se aceptan (005, FR-020)", async ({ baseURL }) => {
    expectAccepted(await exchangeChunked(portOf(baseURL), [JSON_TYPE], padded(CORDOBA, LIMIT)));
  });
});

// ---- Por encima del límite: 413 sin esperar el contenido (FR-020, FR-021, FR-026) ----

test.describe("más de 1024 bytes", () => {
  test("1025 bytes enviados con el tamaño declarado: 413 y el backend no recibe nada (005, FR-020, FR-026, FR-028)", async ({
    baseURL,
  }) => {
    const before = await backendTotal();

    const response = await exchange(
      portOf(baseURL),
      [JSON_TYPE, `Content-Length: ${LIMIT + 1}`],
      padded(SENTINEL, LIMIT + 1),
    );

    expectRejection(response, 413);
    expect(await backendTotal()).toBe(before);
  });

  test("1025 bytes por partes, sin tamaño declarado: 413 y el backend no recibe nada (005, FR-020, FR-021, FR-026, FR-028)", async ({
    baseURL,
  }) => {
    const before = await backendTotal();

    const response = await exchangeChunked(portOf(baseURL), [JSON_TYPE], padded(SENTINEL, LIMIT + 1));

    expectRejection(response, 413);
    expect(await backendTotal()).toBe(before);
  });

  for (const declared of [LIMIT + 1, 2048, OFFERED]) {
    test(`con ${declared} bytes declarados y nada enviado: 413 en menos de 1 s y el backend no recibe nada (005, FR-020, FR-021, FR-026, FR-028)`, async ({
      baseURL,
    }) => {
      const before = await backendTotal();

      const response = await exchange(portOf(baseURL), [JSON_TYPE, `Content-Length: ${declared}`], "", 2000);

      expectRejection(response, 413);
      expect(response.elapsedMs, "tiempo hasta la respuesta, sin que llegue el contenido").toBeLessThan(1000);
      expect(await backendTotal()).toBe(before);
    });
  }

  test("1025 bytes declarados y solo 100 enviados: 413 en menos de 1 s (005, FR-020, FR-021)", async ({ baseURL }) => {
    const response = await exchange(
      portOf(baseURL),
      [JSON_TYPE, `Content-Length: ${LIMIT + 1}`],
      padded(SENTINEL, 100).slice(0, 100),
      2000,
    );

    expectRejection(response, 413);
    expect(response.elapsedMs).toBeLessThan(1000);
  });

  test("300 MB por partes, sin tamaño: 413 antes de terminar y con pocos bytes aceptados (005, FR-021, SC-005, FR-026)", async ({
    baseURL,
  }) => {
    const before = await backendTotal();
    const connection = await RawConnection.open(portOf(baseURL));

    const streamed = await connection.stream({
      head: head("POST", PATH, [JSON_TYPE, "Transfer-Encoding: chunked"]),
      chunked: true,
      offered: OFFERED,
      prefix: SENTINEL,
      waitMs: 10_000,
      graceMs: 5000,
    });

    expectRejectionAfterCut(streamed, 413);
    expect(streamed.completed, "el servidor dejó de leer: no se envió todo").toBe(false);
    expect(streamed.bytesWritten, "bytes que el servidor dejó entrar de 300 MB").toBeLessThan(BOUNDED);
    expect(await backendTotal()).toBe(before);
  });

  test("300 MB declarados y enviados: 413 antes de terminar y con pocos bytes aceptados (005, FR-020, FR-021, SC-005, FR-026)", async ({
    baseURL,
  }) => {
    const before = await backendTotal();
    const connection = await RawConnection.open(portOf(baseURL));

    const streamed = await connection.stream({
      head: head("POST", PATH, [JSON_TYPE, `Content-Length: ${OFFERED}`]),
      chunked: false,
      offered: OFFERED,
      prefix: SENTINEL,
      waitMs: 10_000,
      graceMs: 5000,
    });

    expectRejectionAfterCut(streamed, 413);
    expect(streamed.completed).toBe(false);
    expect(streamed.bytesWritten).toBeLessThan(BOUNDED);
    expect(await backendTotal()).toBe(before);
  });

  test("413 prevalece sobre 400: un contenido grande que no es JSON se rechaza por tamaño (005, FR-020, FR-080)", async ({
    baseURL,
  }) => {
    const body = "no es json ".repeat(200);

    const response = await exchange(portOf(baseURL), [JSON_TYPE, `Content-Length: ${Buffer.byteLength(body)}`], body);

    expect(Buffer.byteLength(body)).toBeGreaterThan(LIMIT);
    expectRejection(response, 413);
  });
});

// ---- Tipo de contenido (FR-022) ----

test.describe("tipo de contenido", () => {
  const rejectedTypes = [
    "text/plain",
    "application/x-www-form-urlencoded",
    "application/xml",
    "multipart/form-data; boundary=x",
    "application/jsonp",
    "text/json",
  ];

  for (const type of rejectedTypes) {
    test(`${type}: 415 y el backend no recibe nada (005, FR-022, FR-026, FR-028)`, async ({ baseURL }) => {
      const before = await backendTotal();

      const response = await exchange(
        portOf(baseURL),
        [`Content-Type: ${type}`, `Content-Length: ${SENTINEL.length}`],
        SENTINEL,
      );

      expectRejection(response, 415);
      expect(await backendTotal()).toBe(before);
    });
  }

  test("sin tipo declarado: 415 y el backend no recibe nada (005, FR-022, FR-026, FR-028)", async ({ baseURL }) => {
    const before = await backendTotal();

    const response = await exchange(portOf(baseURL), [`Content-Length: ${SENTINEL.length}`], SENTINEL);

    expectRejection(response, 415);
    expect(await backendTotal()).toBe(before);
  });

  for (const type of [
    "application/json; charset=utf-8",
    "application/json;charset=UTF-8",
    "application/json; charset=ISO-8859-1",
  ]) {
    test(`${type}: se acepta (005, FR-022)`, async ({ baseURL }) => {
      expectAccepted(await exchange(portOf(baseURL), [`Content-Type: ${type}`, `Content-Length: ${CORDOBA.length}`], CORDOBA));
    });
  }

  test("otro tipo con 1025 bytes declarados y nada enviado: prevalece 415, en menos de 1 s (005, FR-022, FR-080)", async ({
    baseURL,
  }) => {
    const response = await exchange(
      portOf(baseURL),
      ["Content-Type: text/plain", `Content-Length: ${LIMIT + 1}`],
      "",
      2000,
    );

    expectRejection(response, 415);
    expect(response.elapsedMs).toBeLessThan(1000);
  });

  test("otro tipo con 300 MB por partes: prevalece 415 y los bytes aceptados quedan acotados (005, FR-022, FR-080, SC-005)", async ({
    baseURL,
  }) => {
    const before = await backendTotal();
    const connection = await RawConnection.open(portOf(baseURL));

    const streamed = await connection.stream({
      head: head("POST", PATH, ["Content-Type: text/plain", "Transfer-Encoding: chunked"]),
      chunked: true,
      offered: OFFERED,
      prefix: SENTINEL,
      waitMs: 10_000,
      graceMs: 5000,
    });

    expectRejectionAfterCut(streamed, 415);
    expect(streamed.completed).toBe(false);
    expect(streamed.bytesWritten).toBeLessThan(BOUNDED);
    expect(await backendTotal()).toBe(before);
  });
});
