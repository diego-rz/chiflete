import { expect, test } from "@playwright/test";
import type { components } from "../../src/lib/api-types";
import { OwnServer } from "./own-server";
import { head, mockBackendKeys, RawConnection, type RawResponse } from "./raw-http";

/**
 * Peticiones no previstas (005, US3), con sockets contra el build y el backend simulado: valores,
 * codificaciones, métodos, rutas y contenidos que no corresponden. Cada fila se rechaza con el estado
 * del contrato y el cuerpo `INVALID_REQUEST` (o ninguno, si el método no lo admite), sin llegar al
 * backend (FR-026, FR-028) y sin que el servidor lo registre como un fallo (FR-030, SC-006).
 *
 * Para saber si algo llegó al backend, cada fila lleva un valor que ninguna otra usa (un número `61.NNN`
 * o un texto `zqmNNNx`): el backend simulado cuenta lo recibido por clave, y estas cuentas no se mezclan
 * con las de otras pruebas aunque corran en paralelo.
 *
 * El formato de los parámetros de consulta lo decide el backend: el frontend los reenvía como texto, sin
 * convertirlos ni normalizarlos (FR-023, FR-024). Lo que decide el frontend es la codificación (FR-079),
 * la forma del contenido de la ubicación (FR-025), los métodos y las rutas (FR-027).
 */

const invalidRequest = { code: "INVALID_REQUEST" } satisfies components["schemas"]["Error"];
const noCityFound = { code: "NO_CITY_FOUND" } satisfies components["schemas"]["Error"];

const CITIES = "/api/cities";
const WEATHER = "/api/current-weather";
const FORECAST = "/api/daily-forecast";
const NEAREST = "/api/nearest-city";
const JSON_TYPE = "Content-Type: application/json";
const MIB = 1024 * 1024;

let counter = 0;
/**
 * Valores que solo usa una fila: un número `61.NNNAAAAAA` y un texto `zqmNNNAAAAAAx`. Además del orden de la
 * fila (NNN), llevan seis cifras al azar: las filas se crean en cada proceso de prueba, y con las
 * repeticiones (`--repeat-each`) una misma fila se ejecuta varias veces, y ninguna debe contar lo que
 * recibió el backend simulado en otra.
 */
function unique(): { num: string; text: string } {
  counter += 1;
  const id = `${String(counter).padStart(3, "0")}${String(Math.floor(Math.random() * 1_000_000)).padStart(6, "0")}`;
  return { num: `61.${id}`, text: `zqm${id}x` };
}

function portOf(baseURL: string | undefined): number {
  return Number(new URL(baseURL ?? "http://127.0.0.1:3100").port);
}

interface Options {
  headers?: string[];
  body?: string | Buffer;
  timeoutMs?: number;
}

/** Abre una conexión, envía la petición (con el tamaño declarado si lleva contenido) y lee la respuesta. */
async function send(port: number, method: string, target: string, options: Options = {}): Promise<RawResponse> {
  const connection = await RawConnection.open(port);
  try {
    const headers = [...(options.headers ?? [])];
    const body = options.body;
    if (body !== undefined) headers.push(`Content-Length: ${Buffer.byteLength(body)}`);
    connection.write(head(method, target, headers));
    if (body !== undefined && Buffer.byteLength(body) > 0) connection.write(body);
    const response = await connection.response(options.timeoutMs ?? 10_000, { noBody: method === "HEAD" });
    expect(response, `la respuesta llegó en ${options.timeoutMs ?? 10_000} ms`).not.toBeNull();
    return response as RawResponse;
  } finally {
    await connection.close();
  }
}

/** Declara `declared` bytes de contenido y no envía ninguno: la respuesta no puede esperarlos. */
async function sendDeclared(
  port: number,
  method: string,
  target: string,
  headers: string[],
  declared: number,
): Promise<RawResponse> {
  const connection = await RawConnection.open(port);
  try {
    connection.write(head(method, target, [...headers, `Content-Length: ${declared}`]));
    const response = await connection.response(3000, { noBody: method === "HEAD" });
    expect(response, "la respuesta llegó sin esperar el contenido").not.toBeNull();
    return response as RawResponse;
  } finally {
    await connection.close();
  }
}

/** Contenido por partes, sin tamaño declarado, en tres trozos. */
async function sendChunked(port: number, target: string, headers: string[], body: string): Promise<RawResponse> {
  const connection = await RawConnection.open(port);
  try {
    connection.write(head("POST", target, [...headers, "Transfer-Encoding: chunked"]));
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

/** Cuántas peticiones recibió el backend simulado cuya clave contiene `marker`. */
async function arrivedAtBackend(marker: string): Promise<number> {
  const received = await mockBackendKeys();
  return Object.entries(received)
    .filter(([key]) => key.includes(marker))
    .reduce((total, [, n]) => total + n, 0);
}

/** Las claves que recibió el backend simulado y contienen `marker`. */
async function keysWith(marker: string): Promise<string[]> {
  return Object.keys(await mockBackendKeys()).filter((key) => key.includes(marker));
}

/** El rechazo del contrato: estado exacto, tipo JSON y `INVALID_REQUEST` (sin cuerpo si es la respuesta a un HEAD). */
function expectContractRejection(response: RawResponse, status: number, method: string): void {
  expect(response.status, response.body).toBe(status);
  if (method === "HEAD") {
    expect(response.body).toBe("");
    return;
  }
  expect(response.headers["content-type"]).toContain("application/json");
  expect(JSON.parse(response.body)).toEqual(invalidRequest);
}

/** Lo mismo, pero en TRACE la plataforma puede no llevar cuerpo: se admite el del contrato o ninguno. */
function expectContractRejectionOrNone(response: RawResponse, status: number, method: string): void {
  if (method === "TRACE" && response.body === "") {
    expect(response.status).toBe(status);
    return;
  }
  expectContractRejection(response, status, method);
}

function allowOf(response: RawResponse): string[] {
  return (response.headers["allow"] ?? "")
    .split(",")
    .map((token) => token.trim().toUpperCase())
    .filter((token) => token !== "")
    .sort();
}

/** Parámetros que el backend simulado recibió en la única petición cuya clave contiene `marker`. */
async function forwardedParams(marker: string): Promise<URLSearchParams> {
  const keys = await keysWith(marker);
  expect(keys, `el backend recibió exactamente una petición con ${marker}`).toHaveLength(1);
  const key = keys[0] as string;
  return new URLSearchParams(key.slice(key.indexOf("?") + 1));
}

// =======================================================================================
// Parámetros de consulta: se reenvían como texto, sin cambiar (FR-023, FR-024)
// =======================================================================================

test.describe("parámetros de consulta reenviados sin cambiar", () => {
  const coordinateValues = [
    "", "1e1", "1E+1", "0x1F", ".5", "5.", "-", "NaN", "Infinity", "1.5d", "91.7777", "-91", "181", "1000",
    "%201.5", "1.5%20", "+1.5", "%2B1.5", "abc", "99999999999999999999", "-0", "0", "-31.4135", "00",
  ];
  for (const operation of [WEATHER, FORECAST]) {
    for (const name of ["latitude", "longitude"]) {
      for (const value of coordinateValues) {
        const mark = unique();
        const other = name === "latitude" ? "longitude" : "latitude";
        test(`${operation}: ${name}="${value}" llega al backend como texto, no como número (005, FR-023, FR-025)`, async ({
          baseURL,
        }) => {
          const response = await send(portOf(baseURL), "GET", `${operation}?${name}=${value}&${other}=${mark.num}`);

          expect(response.status, "el estado es el del backend, no uno propio").toBe(200);
          const params = await forwardedParams(mark.num);
          expect(params.get(name), "valor reenviado, decodificado").toBe(new URLSearchParams(`p=${value}`).get("p"));
          expect(params.get(other)).toBe(mark.num);
        });
      }
    }
  }

  for (const operation of [WEATHER, FORECAST]) {
    for (const name of ["latitude", "longitude"]) {
      const mark = unique();
      const other = name === "latitude" ? "longitude" : "latitude";
      test(`${operation}: sin ${name}, el backend lo recibe ausente y no como 0 (005, FR-023)`, async ({ baseURL }) => {
        const response = await send(portOf(baseURL), "GET", `${operation}?${other}=${mark.num}`);

        expect(response.status).toBe(200);
        const params = await forwardedParams(mark.num);
        expect(params.has(name), `${name} no se reenvía si no llegó`).toBe(false);
      });
    }
  }

  for (const value of ["", "-1", "100", "1.5", "abc", "1e1", "99999999999999999999", "%201", "+1", "0", "99"]) {
    const mark = unique();
    test(`${CITIES}: offset="${value}" llega al backend como texto (005, FR-024)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), "GET", `${CITIES}?query=${mark.text}&offset=${value}`);

      expect(response.status, "el estado es el del backend, no uno propio").toBe(200);
      const params = await forwardedParams(mark.text);
      expect(params.get("offset")).toBe(new URLSearchParams(`p=${value}`).get("p"));
      expect(params.get("query")).toBe(mark.text);
    });
  }

  test(`${CITIES}: sin offset, el backend lo recibe ausente o con 0, que es lo que vale si se omite (005, FR-024)`, async ({
    baseURL,
  }) => {
    const mark = unique();

    const response = await send(portOf(baseURL), "GET", `${CITIES}?query=${mark.text}`);

    expect(response.status).toBe(200);
    expect([null, "0"]).toContain((await forwardedParams(mark.text)).get("offset"));
  });
});

// =======================================================================================
// Codificación no válida: 400 en las operaciones de la API (FR-079)
// =======================================================================================

test.describe("codificación de la consulta", () => {
  const invalidEncodings = ["%ZZ", "%", "%A", "%G1", "%C3%28", "%FF", "%C0%AF", "%ED%A0%80", "%80", "%E0%80%80", "%F8%88%80%80%80"];

  for (const bad of invalidEncodings) {
    const operations = [
      (m: { num: string; text: string }) => ({ method: "GET", target: `${CITIES}?query=${m.text}&x=${bad}`, marker: m.text }),
      (m: { num: string; text: string }) => ({ method: "GET", target: `${WEATHER}?latitude=${m.num}&longitude=-64.18&x=${bad}`, marker: m.num }),
      (m: { num: string; text: string }) => ({ method: "GET", target: `${FORECAST}?latitude=${m.num}&longitude=-64.18&x=${bad}`, marker: m.num }),
      (m: { num: string; text: string }) => ({ method: "GET", target: `${CITIES}?query=${bad}&offset=${m.num}`, marker: m.num }),
      (m: { num: string; text: string }) => ({ method: "GET", target: `${WEATHER}?latitude=${bad}&longitude=${m.num}`, marker: m.num }),
      (m: { num: string; text: string }) => ({ method: "GET", target: `${FORECAST}?${bad}=1&latitude=${m.num}&longitude=1`, marker: m.num }),
      (m: { num: string; text: string }) => ({ method: "HEAD", target: `${WEATHER}?latitude=${m.num}&longitude=1&x=${bad}`, marker: m.num }),
    ];
    for (const build of operations) {
      const mark = unique();
      const { method, target, marker } = build(mark);
      test(`${method} ${target.replace(mark.num, "N").replace(mark.text, "T")}: 400 y no llega al backend (005, FR-079, FR-026, FR-028)`, async ({
        baseURL,
      }) => {
        const response = await send(portOf(baseURL), method, target);

        expectContractRejection(response, 400, method);
        expect(await arrivedAtBackend(marker)).toBe(0);
      });
    }

    const mark = unique();
    test(`POST ${NEAREST}?x=${bad} con una ubicación válida: 400 y no llega al backend (005, FR-079, FR-026, FR-028)`, async ({
      baseURL,
    }) => {
      const response = await send(portOf(baseURL), "POST", `${NEAREST}?x=${bad}`, {
        headers: [JSON_TYPE],
        body: `{"latitude":${mark.num},"longitude":-64.18}`,
      });

      expectContractRejection(response, 400, "POST");
      expect(await arrivedAtBackend(mark.num)).toBe(0);
    });
  }

  for (const target of [
    `${CITIES}?query=C%C3%B3rdoba`,
    `${CITIES}?query=San+Juan`,
    `${CITIES}?query=zqm900x&x=%C3%B3`,
    `${CITIES}?query=zqm901x&x=%7E%2B%25`,
    `${CITIES}?query=%E2%82%AC%E2%82%AC%E2%82%AC`,
    `${WEATHER}?latitude=%2D31.42&longitude=-64.18`,
    `${FORECAST}?latitude=-31.42&longitude=-64.18&x=%F0%9F%99%82`,
  ]) {
    test(`GET ${target}: la codificación válida no se rechaza (005, FR-079)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), "GET", target);

      expect(response.status).toBe(200);
    });
  }

  test("la página y los recursos estáticos quedan fuera: una consulta mal codificada se atiende (005, FR-079)", async ({
    baseURL,
  }) => {
    const page = await send(portOf(baseURL), "GET", "/?x=%ZZ");

    expect(page.status).toBe(200);
    expect(page.headers["content-type"]).toContain("text/html");
  });

  // Nota para el implementador: `x-chiflete-guard` es el nombre fijado para la cabecera interna con la
  // que la guarda marca una consulta mal codificada. Lo que envíe el cliente con ese nombre no puede
  // tener efecto: la guarda la borra o la sobrescribe siempre antes de decidir.
  const guardHeaderValues = ["", "1", "true", "ok", "valid", "bad-encoding", "invalid-encoding", "encoding", "query", "%ZZ", "x".repeat(300)];

  for (const value of guardHeaderValues) {
    const label = value.length > 20 ? `${value.slice(0, 5)}... (${value.length} caracteres)` : `"${value}"`;
    const header = `x-chiflete-guard: ${value}`;

    test(`la cabecera interna x-chiflete-guard con ${label} no tiene efecto: la consulta bien codificada se atiende (005, FR-079)`, async ({
      baseURL,
    }) => {
      const mark = unique();

      const response = await send(portOf(baseURL), "GET", `${CITIES}?query=${mark.text}`, { headers: [header] });

      expect(response.status, response.body).toBe(200);
      expect(await arrivedAtBackend(mark.text)).toBe(1);
    });

    test(`la cabecera interna x-chiflete-guard con ${label} no cambia el rechazo de la consulta mal codificada (005, FR-079, FR-026)`, async ({
      baseURL,
    }) => {
      const mark = unique();

      const response = await send(portOf(baseURL), "GET", `${CITIES}?query=${mark.text}&x=%ZZ`, { headers: [header] });

      expectContractRejection(response, 400, "GET");
      expect(await arrivedAtBackend(mark.text)).toBe(0);
    });

    test(`la cabecera interna x-chiflete-guard con ${label} no cambia la página ni una ruta no publicada (005, FR-079, FR-080)`, async ({
      baseURL,
    }) => {
      const port = portOf(baseURL);

      const page = await send(port, "GET", "/?x=%ZZ", { headers: [header] });
      const unknown = await send(port, "GET", "/api/zqm-no-existe", { headers: [header] });

      expect(page.status).toBe(200);
      expect(page.headers["content-type"]).toContain("text/html");
      expect(unknown.status).toBe(404);
    });
  }
});

// =======================================================================================
// Forma del contenido de la ubicación (FR-025)
// =======================================================================================

test.describe("contenido de la ubicación", () => {
  function invalid(label: string, build: (num: string) => string): void {
    const mark = unique();
    test(`contenido ${label}: 400 y no llega al backend (005, FR-025, FR-026, FR-028)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), "POST", NEAREST, { headers: [JSON_TYPE], body: build(mark.num) });

      expectContractRejection(response, 400, "POST");
      expect(await arrivedAtBackend(mark.num)).toBe(0);
    });
  }

  const shapes: [string, (n: string) => string][] = [
    ["null", () => "null"],
    ["lista vacía", () => "[]"],
    ["lista de números", (n) => `[${n},-64.18]`],
    ["texto", () => '"texto"'],
    ["número", (n) => n],
    ["verdadero", () => "true"],
    ["objeto vacío", () => "{}"],
    ["solo latitud", (n) => `{"latitude":${n}}`],
    ["solo longitud", (n) => `{"longitude":${n}}`],
    ["otros nombres", (n) => `{"lat":${n},"lon":-64.18}`],
    ["latitud nula", (n) => `{"latitude":null,"longitude":${n}}`],
    ["longitud nula", (n) => `{"latitude":${n},"longitude":null}`],
    ["listas y objetos", (n) => `{"latitude":[${n}],"longitude":{}}`],
    ["booleanos", () => '{"latitude":true,"longitude":false}'],
    ["anidado", (n) => `{"location":{"latitude":${n},"longitude":-64.18}}`],
    ["números como texto", (n) => `{"latitude":"${n}","longitude":"-64.18"}`],
    ["una coordenada como texto", (n) => `{"latitude":${n},"longitude":"-64.18"}`],
    ["textos vacíos", () => '{"latitude":"","longitude":""}'],
    ["latitud sobre 90", () => '{"latitude":91.7777,"longitude":-64.18}'],
    ["latitud bajo -90", () => '{"latitude":-90.0001,"longitude":0}'],
    ["longitud sobre 180", (n) => `{"latitude":${n},"longitude":180.0001}`],
    ["longitud bajo -180", (n) => `{"latitude":${n},"longitude":-181}`],
    ["latitud fuera de rango con exponente", () => '{"latitude":9.1e1,"longitude":0}'],
    ["longitud fuera de rango con exponente", (n) => `{"latitude":${n},"longitude":1.81e2}`],
    ["exponente desbordado", () => '{"latitude":1e400,"longitude":0}'],
    ["JSON cortado", () => '{"latitude":'],
    ["JSON sin cerrar", (n) => `{"latitude":${n},"longitude":-64.18`],
    ["claves sin comillas", (n) => `{latitude:${n},longitude:-64.18}`],
    ["comillas simples", (n) => `{'latitude':${n},'longitude':-64.18}`],
    ["ceros a la izquierda", () => '{"latitude":01,"longitude":0}'],
    ["NaN", () => '{"latitude":NaN,"longitude":0}'],
    ["comas de más", (n) => `{"latitude":${n},,"longitude":-64.18}`],
    ["texto que no es JSON", () => "zqmbody"],
    ["llave suelta", () => "{"],
    ["solo espacios", () => "   "],
    ["vacío", () => ""],
  ];
  for (const [label, build] of shapes) invalid(label, build);

  test("contenido que no es UTF-8 válido: 400 y no llega al backend (005, FR-025, FR-026, FR-028)", async ({ baseURL }) => {
    const body = Buffer.from([0x7b, 0x22, 0x6c, 0x22, 0x3a, 0xff, 0xfe, 0x7d]);

    const response = await send(portOf(baseURL), "POST", NEAREST, { headers: [JSON_TYPE], body });

    expectContractRejection(response, 400, "POST");
  });

  test("ningún contenido rechazado se reenvía sin ubicación ni con una forma extraña (005, FR-025, FR-026)", async ({
    baseURL,
  }) => {
    for (const body of ["{}", "null", "[]", '{"latitude":null,"longitude":null}', '{"latitude":"a","longitude":"b"}']) {
      await send(portOf(baseURL), "POST", NEAREST, { headers: [JSON_TYPE], body });
    }

    for (const key of ["undefined", "null", "NaN", "a,b", "[", "[object"]) {
      expect(await arrivedAtBackend(`POST /api/v1/nearest-city ${key}`), `clave reenviada: ${key}`).toBe(0);
    }
  });

  const accepted: [string, string, number, unknown][] = [
    ["con exponente", '{"latitude":-3.142e1,"longitude":-6.418E1}', 200, undefined],
    ["con exponente y signo", '{"latitude":-31.42e0,"longitude":-64.18E+0}', 200, undefined],
    ["con espacios y otro orden", '{ "longitude" : -64.18 , "latitude" : -31.42 }', 200, undefined],
    ["1e1 es un número válido", '{"latitude":1e1,"longitude":1e1}', 404, noCityFound],
    ["los extremos positivos", '{"latitude":90,"longitude":180}', 404, noCityFound],
    ["los extremos negativos", '{"latitude":-90,"longitude":-180}', 404, noCityFound],
    ["los extremos con exponente", '{"latitude":9e1,"longitude":1.8e2}', 404, noCityFound],
    ["el cero no es un dato ausente", '{"latitude":0,"longitude":0}', 502, { code: "PROVIDER_UNAVAILABLE" }],
  ];
  for (const [label, body, status, expected] of accepted) {
    test(`contenido ${label}: se acepta y llega al backend (005, FR-025)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), "POST", NEAREST, { headers: [JSON_TYPE], body });

      expect(response.status, response.body).toBe(status);
      if (expected !== undefined) expect(JSON.parse(response.body)).toEqual(expected);
      else expect(JSON.parse(response.body)).toMatchObject({ city: { name: "Córdoba" }, distance: 1.7 });
    });
  }
});

// =======================================================================================
// Métodos (FR-027)
// =======================================================================================

test.describe("métodos de la API", () => {
  /** Una consulta correcta de cada operación de lectura, con un valor que solo usa la fila que la pide. */
  const routes = [
    { path: CITIES, query: (m: { num: string; text: string }) => `?query=${m.text}`, marker: (m: { num: string; text: string }) => m.text },
    { path: WEATHER, query: (m: { num: string; text: string }) => `?latitude=${m.num}&longitude=${m.num}`, marker: (m: { num: string; text: string }) => m.num },
    { path: FORECAST, query: (m: { num: string; text: string }) => `?latitude=${m.num}&longitude=${m.num}`, marker: (m: { num: string; text: string }) => m.num },
  ];
  const allow = ["GET", "HEAD", "OPTIONS"];

  for (const { path, query, marker } of routes) {
    const options = unique();
    test(`OPTIONS ${path}: 204 con Allow ${allow.join(", ")} y sin llamar al backend (005, FR-027, FR-026)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), "OPTIONS", `${path}${query(options)}`);

      expect(response.status).toBe(204);
      expect(allowOf(response)).toEqual([...allow].sort());
      expect(response.body).toBe("");
      expect(await arrivedAtBackend(marker(options))).toBe(0);
    });

    const headMark = unique();
    test(`HEAD ${path}: se atiende como GET, sin cuerpo (005, FR-027)`, async ({ baseURL }) => {
      const headResponse = await send(portOf(baseURL), "HEAD", `${path}${query(headMark)}`);
      const get = await send(portOf(baseURL), "GET", `${path}${query(headMark)}`);

      expect(headResponse.status).toBe(200);
      expect(get.status).toBe(200);
      expect(headResponse.body).toBe("");
      expect(get.body).not.toBe("");
      expect(headResponse.headers["content-type"]).toBe(get.headers["content-type"]);
    });

    for (const method of ["POST", "PUT", "PATCH", "DELETE", "TRACE", "PROPFIND", "LOCK", "LINK", "SEARCH", "PURGE"]) {
      const mark = unique();
      test(`${method} ${path}: 405 con el mismo Allow y sin llamar al backend (005, FR-027, FR-026, FR-028)`, async ({
        baseURL,
      }) => {
        const response = await send(portOf(baseURL), method, `${path}${query(mark)}`);

        expectContractRejectionOrNone(response, 405, method);
        expect(allowOf(response)).toEqual([...allow].sort());
        expect(await arrivedAtBackend(marker(mark))).toBe(0);
      });
    }
  }

  test(`OPTIONS ${NEAREST}: 204 con Allow OPTIONS, POST (005, FR-027)`, async ({ baseURL }) => {
    const response = await send(portOf(baseURL), "OPTIONS", NEAREST);

    expect(response.status).toBe(204);
    expect(allowOf(response)).toEqual(["OPTIONS", "POST"]);
    expect(response.body).toBe("");
  });

  for (const method of ["GET", "HEAD", "PUT", "PATCH", "DELETE", "TRACE", "PROPFIND", "LOCK", "SEARCH"]) {
    test(`${method} ${NEAREST}: 405 con Allow OPTIONS, POST (005, FR-027, FR-028)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), method, NEAREST);

      expectContractRejectionOrNone(response, 405, method);
      expect(allowOf(response)).toEqual(["OPTIONS", "POST"]);
    });
  }

  test("cualquiera de los métodos no admitidos sigue dando 405 aunque lleve contenido (005, FR-027, FR-081)", async ({
    baseURL,
  }) => {
    for (const method of ["PUT", "PATCH", "DELETE", "POST"]) {
      const response = await send(portOf(baseURL), method, `${WEATHER}?latitude=1&longitude=2`, {
        headers: ["Content-Type: application/x-www-form-urlencoded"],
        body: "latitude=3&longitude=4",
      });

      expectContractRejection(response, 405, method);
    }
  });
});

// =======================================================================================
// Rutas de la API y de la página (FR-027, FR-028)
// =======================================================================================

test.describe("rutas", () => {
  const unknownApiPaths = [
    "/api/nope", "/api/v1/cities", "/api/v1/current-weather", "/api/cities/", "/api/cities/extra", "/api/current-weather/",
    "/api/nearest-city/", "/api/", "/api/%ZZ", "/api/cities/%ZZ", "/api/%C3%28", "/api/zqmpath", "/api/cities%2F",
    "/api/nope/deep/er",
  ];
  const everyMethod = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND"];

  for (const path of unknownApiPaths) {
    for (const method of everyMethod) {
      test(`${method} ${path}: 404 con el cuerpo del contrato (005, FR-027, FR-028, FR-080)`, async ({ baseURL }) => {
        const response = await send(portOf(baseURL), method, path);

        expectContractRejectionOrNone(response, 404, method);
      });
    }
  }

  test("una ruta de la API con barra final y consulta también da 404, no una redirección (005, FR-027)", async ({ baseURL }) => {
    for (const target of [`${CITIES}/?query=zqm950x`, `${WEATHER}/?latitude=1&longitude=1`, `${NEAREST}/?x=1`]) {
      const response = await send(portOf(baseURL), "GET", target);

      expectContractRejection(response, 404, "GET");
      expect(response.headers["location"]).toBeUndefined();
    }
    expect(await arrivedAtBackend("zqm950x")).toBe(0);
  });

  test("/api sin barra final no es una ruta: 404 (005, FR-027)", async ({ baseURL }) => {
    const response = await send(portOf(baseURL), "GET", "/api");

    expect(response.status).toBe(404);
  });

  test("la página se atiende con GET y con HEAD (005, FR-027)", async ({ baseURL }) => {
    const get = await send(portOf(baseURL), "GET", "/");
    const headResponse = await send(portOf(baseURL), "HEAD", "/");

    expect(get.status).toBe(200);
    expect(get.headers["content-type"]).toContain("text/html");
    expect(headResponse.status).toBe(200);
    expect(headResponse.body).toBe("");
  });

  /** El primer recurso estático (script o estilo) que enlaza la página. */
  async function staticAsset(port: number): Promise<string> {
    const page = await send(port, "GET", "/");
    const found = /\/_next\/static\/[^"'\s\\]+\.(?:js|css)/.exec(page.body);
    expect(found, "la página enlaza algún recurso estático").not.toBeNull();
    return (found as RegExpExecArray)[0];
  }

  test("un recurso estático se atiende con GET y con HEAD (005, FR-027)", async ({ baseURL }) => {
    const asset = await staticAsset(portOf(baseURL));

    const get = await send(portOf(baseURL), "GET", asset);
    const headResponse = await send(portOf(baseURL), "HEAD", asset);

    expect(get.status).toBe(200);
    expect(headResponse.status).toBe(200);
    expect(headResponse.body).toBe("");
  });

  for (const method of ["POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND", "LOCK"]) {
    test(`${method} en la página: 405 (005, FR-027)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), method, "/");

      expect(response.status, response.body).toBe(405);
    });

    test(`${method} en un recurso estático: 405 (005, FR-027)`, async ({ baseURL }) => {
      const asset = await staticAsset(portOf(baseURL));

      const response = await send(portOf(baseURL), method, asset);

      expect(response.status, response.body).toBe(405);
    });

    test(`${method} en el icono de la página: 405 (005, FR-027)`, async ({ baseURL }) => {
      const response = await send(portOf(baseURL), method, "/favicon.ico");

      expect(response.status, response.body).toBe(405);
    });
  }

  for (const path of ["/nope", "/nope/deep", "/zqm-page", "/index.html", "/_next/static/chunks/zqm-inexistente.js"]) {
    for (const method of ["GET", "HEAD"]) {
      test(`${method} ${path}: una ruta desconocida da 404 (005, FR-027)`, async ({ baseURL }) => {
        const response = await send(portOf(baseURL), method, path);

        expect(response.status).toBe(404);
        if (method === "HEAD") expect(response.body).toBe("");
      });
    }
  }
});

// =======================================================================================
// Varios motivos a la vez: 404, 405, 415, 413 y 400 (FR-080)
// =======================================================================================

test.describe("orden de los rechazos", () => {
  const plain = "Content-Type: text/plain";

  test("ruta desconocida con método, tipo, tamaño declarado y consulta incorrectos: 404 sin esperar el contenido (005, FR-080, FR-081)", async ({
    baseURL,
  }) => {
    const mark = unique();

    const response = await sendDeclared(portOf(baseURL), "PUT", `/api/zqmnope?x=%ZZ&n=${mark.num}`, [plain], 300 * MIB);

    expectContractRejection(response, 404, "PUT");
    expect(await arrivedAtBackend(mark.num)).toBe(0);
  });

  for (const [method, path, query] of [
    ["PUT", CITIES, "?query=%ZZ"],
    ["DELETE", WEATHER, "?latitude=1e1"],
    ["PATCH", FORECAST, "?x=%ZZ"],
    ["PUT", NEAREST, "?x=%ZZ"],
    ["GET", NEAREST, "?x=%ZZ"],
  ] as const) {
    test(`${method} ${path}${query} con tipo y tamaño declarado incorrectos: 405 antes que 415, 413 y 400 (005, FR-080, FR-081)`, async ({
      baseURL,
    }) => {
      const response = await sendDeclared(portOf(baseURL), method, `${path}${query}`, [plain], 2000);

      expectContractRejection(response, 405, method);
    });
  }

  test("tipo no admitido con tamaño declarado y consulta incorrectos: 415 antes que 413 y 400, sin esperar el contenido (005, FR-022, FR-080)", async ({
    baseURL,
  }) => {
    const response = await sendDeclared(portOf(baseURL), "POST", `${NEAREST}?x=%ZZ`, [plain], 2000);

    expectContractRejection(response, 415, "POST");
    expect(response.elapsedMs).toBeLessThan(1000);
  });

  test("más de 1024 bytes por partes con una consulta mal codificada: 413 antes que 400 (005, FR-020, FR-079, FR-080)", async ({
    baseURL,
  }) => {
    const mark = unique();
    const body = `{"latitude":${mark.num},"longitude":-64.18}${" ".repeat(1100)}`;

    const response = await sendChunked(portOf(baseURL), `${NEAREST}?x=%ZZ`, [JSON_TYPE], body);

    expectContractRejection(response, 413, "POST");
    expect(await arrivedAtBackend(mark.num)).toBe(0);
  });

  test("más de 1024 bytes declarados con una consulta mal codificada: 413 antes que 400, sin esperar el contenido (005, FR-020, FR-079, FR-080)", async ({
    baseURL,
  }) => {
    const response = await sendDeclared(portOf(baseURL), "POST", `${NEAREST}?x=%ZZ`, [JSON_TYPE], 5000);

    expectContractRejection(response, 413, "POST");
    expect(response.elapsedMs).toBeLessThan(1000);
  });

  test("consulta mal codificada con un contenido pequeño válido, ilegible o con otra forma: siempre 400 (005, FR-079, FR-080)", async ({
    baseURL,
  }) => {
    const mark = unique();
    for (const body of [`{"latitude":${mark.num},"longitude":-64.18}`, '{"latitude":', "null", `{"latitude":"${mark.num}"}`]) {
      const response = await send(portOf(baseURL), "POST", `${NEAREST}?x=%ZZ`, { headers: [JSON_TYPE], body });

      expectContractRejection(response, 400, "POST");
    }
    expect(await arrivedAtBackend(mark.num)).toBe(0);
  });

  test("consulta mal codificada y parámetros inválidos a la vez: 400 (005, FR-079, FR-080)", async ({ baseURL }) => {
    const mark = unique();

    const response = await send(portOf(baseURL), "GET", `${CITIES}?query=${mark.text}&offset=100&x=%ZZ`);

    expectContractRejection(response, 400, "GET");
    expect(await arrivedAtBackend(mark.text)).toBe(0);
  });
});

// =======================================================================================
// Contenido en rutas y métodos que no lo aceptan: no se espera (FR-081)
// =======================================================================================

test.describe("contenido que la ruta no acepta", () => {
  const declared = [
    { method: "GET", target: "/", status: 200 },
    { method: "HEAD", target: "/", status: 200 },
    { method: "POST", target: "/", status: 405 },
    { method: "PUT", target: "/", status: 405 },
    { method: "GET", target: "/nope", status: 404 },
    { method: "GET", target: `${CITIES}?query=zqm960x`, status: 200 },
    { method: "GET", target: `${WEATHER}?latitude=61.961&longitude=61.961`, status: 200 },
    { method: "GET", target: `${FORECAST}?latitude=61.962&longitude=61.962`, status: 200 },
    { method: "GET", target: `${WEATHER}?latitude=61.963&longitude=%ZZ`, status: 400 },
    { method: "OPTIONS", target: CITIES, status: 204 },
    { method: "POST", target: `${CITIES}?query=zqm964x`, status: 405 },
    { method: "PUT", target: `${CITIES}?query=zqm965x`, status: 405 },
    { method: "PATCH", target: `${WEATHER}?latitude=61.966&longitude=61.966`, status: 405 },
    { method: "DELETE", target: `${FORECAST}?latitude=61.967&longitude=61.967`, status: 405 },
    { method: "POST", target: "/api/nope", status: 404 },
    { method: "PUT", target: "/api/cities/", status: 404 },
    { method: "GET", target: NEAREST, status: 405 },
    { method: "PUT", target: NEAREST, status: 405 },
    { method: "DELETE", target: NEAREST, status: 405 },
  ];

  for (const { method, target, status } of declared) {
    for (const type of ["application/json", "application/x-www-form-urlencoded"]) {
      test(`${method} ${target} con 300 MB declarados (${type}) y no enviados: ${status} en menos de 1 s (005, FR-081, FR-021)`, async ({
        baseURL,
      }) => {
        const response = await sendDeclared(portOf(baseURL), method, target, [`Content-Type: ${type}`], 300 * MIB);

        expect(response.status, response.body).toBe(status);
        expect(response.elapsedMs, "tiempo hasta la respuesta, sin que llegue el contenido").toBeLessThan(1000);
      });
    }
  }

  test("el contenido de una petición no admitida no se interpreta: no aporta los parámetros que faltan (005, FR-081, FR-023)", async ({
    baseURL,
  }) => {
    const mark = unique();

    const response = await send(portOf(baseURL), "GET", `${WEATHER}?latitude=${mark.num}`, {
      headers: ["Content-Type: application/x-www-form-urlencoded"],
      body: "longitude=62.62",
    });

    expect(response.status).toBe(200);
    const params = await forwardedParams(mark.num);
    expect(params.has("longitude"), "el contenido no se usa como parámetro").toBe(false);
  });
});

// =======================================================================================
// Servidor propio: registro y memoria
// =======================================================================================

test.describe("lo que registra el servidor", () => {
  test.describe.configure({ mode: "serial" });
  let server: OwnServer;

  test.beforeAll(async () => {
    server = await OwnServer.start();
  });

  test.afterAll(async () => {
    await server.stop();
  });

  test("ninguna petición incorrecta se registra como error ni deja su contenido en el registro (005, FR-030, FR-026, FR-053, SC-006)", async () => {
    const port = server.port;
    const secret = "zqmlogtext";
    const forwarded = `zqmfwd${unique().text}`;
    const location = "71.9999";
    const requests: [string, string, Options][] = [
      ["GET", `${CITIES}?query=${secret}&x=%ZZ`, {}],
      ["GET", `${WEATHER}?latitude=${location}&longitude=%C3%28`, {}],
      ["HEAD", `${WEATHER}?latitude=${location}&longitude=%FF`, {}],
      ["POST", `${NEAREST}?x=%ZZ`, { headers: [JSON_TYPE], body: `{"latitude":${location},"longitude":0}` }],
      ["POST", NEAREST, { headers: [JSON_TYPE], body: `{"latitude":"${location}","longitude":0}` }],
      ["POST", NEAREST, { headers: [JSON_TYPE], body: `{"latitude":${location},` }],
      ["POST", NEAREST, { headers: [JSON_TYPE], body: "null" }],
      ["POST", NEAREST, { headers: ["Content-Type: text/plain"], body: `{"latitude":${location},"longitude":0}` }],
      ["POST", NEAREST, { headers: [JSON_TYPE], body: `{"latitude":${location},"longitude":0}${" ".repeat(1100)}` }],
      ["PUT", `${WEATHER}?latitude=${location}&longitude=0`, {}],
      ["TRACE", `${CITIES}?query=${secret}`, {}],
      ["OPTIONS", `${CITIES}?query=${secret}`, {}],
      ["DELETE", `${NEAREST}`, {}],
      ["GET", `/api/${secret}path`, {}],
      ["POST", `/api/${secret}path/`, {}],
      ["GET", `/api/%ZZ${secret}`, {}],
      ["PUT", `/api/cities/${secret}`, {}],
      ["POST", "/", {}],
      ["OPTIONS", "/", {}],
      ["TRACE", `/${secret}`, {}],
      ["GET", `/${secret}`, {}],
      ["GET", `/?x=%ZZ${secret}`, {}],
    ];
    for (const [method, target, options] of requests) {
      const response = await send(port, method, target, options);
      expect(response.status, `${method} ${target.replace(secret, "T")}`).toBeLessThan(500);
    }
    // El formato de los parámetros lo decide el backend: estas sí se reenvían, y tampoco se registran.
    await send(port, "GET", `${CITIES}?query=${forwarded}&offset=100`);
    await send(port, "GET", `${FORECAST}?latitude=${forwarded}&longitude=abc`);
    await new Promise((resolve) => setTimeout(resolve, 300));

    const output = server.output();
    const errors = output.filter((line) => {
      if (/⨯|\bError\b|\bunhandled\b|\bat\s.+:\d+:\d+/i.test(line)) return true;
      try {
        const parsed = JSON.parse(line) as Record<string, unknown>;
        return /^(error|fatal)$/i.test(String(parsed["log.level"] ?? parsed["level"] ?? ""));
      } catch {
        return false;
      }
    });
    expect(errors, "líneas de error en el registro").toEqual([]);
    for (const data of [secret, forwarded, location]) {
      expect(output.filter((line) => line.includes(data)), `el registro no lleva ${data}`).toEqual([]);
    }
    expect(await arrivedAtBackend(location), "ninguna de las rechazadas llegó al backend").toBe(0);
    expect(await arrivedAtBackend(secret)).toBe(0);
    expect(await arrivedAtBackend(forwarded), "las dos reenviadas sí llegaron").toBe(2);
  });
});

test.describe("memoria con contenido en rutas que no lo aceptan", () => {
  test.describe.configure({ mode: "serial", timeout: 240_000 });
  let server: OwnServer;

  test.beforeAll(async () => {
    server = await OwnServer.start();
  });

  test.afterAll(async () => {
    await server.stop();
  });

  /**
   * Envía `size` bytes de contenido por una sola conexión persistente y devuelve la respuesta, el
   * momento en que terminó el envío y el pico de memoria residente del servidor mientras tanto.
   */
  async function offer(method: string, target: string, size: number) {
    let peakKiB = await server.residentKiB();
    let sampling = true;
    const sampler = (async () => {
      while (sampling) {
        peakKiB = Math.max(peakKiB, await server.residentKiB());
        await new Promise((resolve) => setTimeout(resolve, 50));
      }
    })();
    const connection = await RawConnection.open(server.port);
    try {
      const streamed = await connection.stream({
        head: head(method, target, ["Content-Type: application/json", `Content-Length: ${size}`], true),
        chunked: false,
        offered: size,
        prefix: "",
        waitMs: 10_000,
        graceMs: 120_000,
      });
      peakKiB = Math.max(peakKiB, await server.residentKiB());
      return { streamed, peakKiB };
    } finally {
      sampling = false;
      await sampler;
    }
  }

  for (const [method, target, status] of [
    ["POST", "/", 405],
    ["PUT", `${CITIES}?query=zqm970x`, 405],
    ["GET", `${WEATHER}?latitude=61.971&longitude=61.971`, 200],
  ] as const) {
    test(`${method} ${target}: con 1,2 GB la respuesta llega antes de terminar el envío y la memoria no crece más de 50 MB sobre la de 300 MB (005, FR-081, SC-005)`, async () => {
      // Un envío previo que no se mide: el arranque también sube la memoria.
      const warm = await offer(method, target, 300 * MIB);
      expect(warm.streamed.response?.status).toBe(status);

      const small = await offer(method, target, 300 * MIB);
      const large = await offer(method, target, 1200 * MIB);

      for (const run of [small, large]) {
        expect(run.streamed.response, "la respuesta llegó").not.toBeNull();
        expect(run.streamed.response?.status, run.streamed.response?.body).toBe(status);
      }
      expect(large.streamed.sendFinishedMs, "se terminó de enviar el 1,2 GB").not.toBeNull();
      expect(
        large.streamed.response?.elapsedMs ?? Number.POSITIVE_INFINITY,
        "la respuesta llegó antes de terminar el envío",
      ).toBeLessThan(large.streamed.sendFinishedMs ?? 0);
      const growthMiB = (large.peakKiB - small.peakKiB) / 1024;
      expect(growthMiB, `pico con 300 MB: ${Math.round(small.peakKiB / 1024)} MiB; con 1,2 GB: ${Math.round(large.peakKiB / 1024)} MiB`).toBeLessThanOrEqual(50);
    });
  }
});
