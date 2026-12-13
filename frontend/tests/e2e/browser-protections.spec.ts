import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import type { APIRequestContext } from "@playwright/test";
import { expect, test } from "./policy";
import { head, RawConnection } from "./raw-http";

/**
 * Protecciones del navegador (005, US4, FR-031 a FR-039, SC-007), contra el build y el backend
 * simulado: cada respuesta que genera la aplicación (la página, un recurso estático, la API, los
 * rechazos, los errores y las redirecciones) lleva las cinco cabeceras con los valores exactos de
 * `research.md` R7 y ninguna cabecera que identifique el producto; y el navegador, con esa política,
 * no deja que otro sitio muestre la página, no carga recursos de otro origen y solo admite la
 * relajación de los scripts en línea.
 *
 * `./policy` hace fallar cualquier prueba que reciba un aviso de política incumplida, salvo los que
 * una prueba provoca a propósito y declara con `policy.takeAll()`.
 *
 * Los valores se escriben aquí y no se leen de `src/lib/security-headers.ts`: la prueba mide lo que
 * pide la especificación, no lo que hace el código.
 *
 * 005, US8 (FR-071): toda respuesta de `/api/*`, correcta o de error, lleva `Cache-Control: no-store`,
 * para que el plazo de las respuestas guardadas del backend sea el único. Va al final del archivo.
 */

/** Las cinco cabeceras y su valor exacto (research R7). */
const PROTECTIONS = {
  "content-security-policy":
    "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self'; object-src 'none'; " +
    "base-uri 'self'; form-action 'self'; frame-ancestors 'none'",
  "x-frame-options": "DENY",
  "x-content-type-options": "nosniff",
  "referrer-policy": "strict-origin-when-cross-origin",
  "permissions-policy": "geolocation=(self), camera=(), microphone=()",
} as const;

/** Cabeceras cuyo fin es identificar el producto, la versión o el servidor (FR-037). */
const PRODUCT_HEADERS = [
  "server",
  "x-powered-by",
  "x-aspnet-version",
  "x-aspnetmvc-version",
  "x-generator",
  "x-application-context",
  "x-runtime",
  "x-version",
  "x-served-by",
  "via",
];

/** Nombres de productos y plataformas que ningún valor de cabecera, sea cual sea su nombre, puede publicar. */
const PRODUCT_NAMES = /next\.?js|node\.?js|\bexpress\b|spring|tomcat|jetty|undertow|netty|apache|coyote|\bjava\b/i;

/** Un sitio ajeno: ninguna prueba sale de la máquina, sus peticiones se atienden o se cortan en el navegador. */
const OTHER_SITE = "http://otro-sitio.test";

const CORDOBA = "latitude=-31.4135&longitude=-64.18105";
const LOCATION = '{"latitude":-31.42,"longitude":-64.18}';

/** Lo que una respuesta deja ver: el estado y todas sus cabeceras, con las repetidas por separado. */
interface Observed {
  status: number;
  headers: { name: string; value: string }[];
}

type Send = (request: APIRequestContext, resources: Resources, port: number) => Promise<Observed>;

interface Resources {
  stylesheet: string;
  script: string;
  font: string;
}

async function viaRequest(
  request: APIRequestContext,
  url: string,
  options: Parameters<APIRequestContext["fetch"]>[1] = {},
): Promise<Observed> {
  const response = await request.fetch(url, { maxRedirects: 0, failOnStatusCode: false, ...options });
  return {
    status: response.status(),
    headers: response.headersArray().map(({ name, value }) => ({ name: name.toLowerCase(), value })),
  };
}

/** Una petición por socket, para lo que el cliente HTTP no deja enviar tal cual (destino `*`, codificaciones rotas). */
async function viaSocket(port: number, method: string, target: string): Promise<Observed> {
  const connection = await RawConnection.open(port);
  try {
    connection.write(head(method, target, []));
    const response = await connection.response(10_000, { noBody: method === "HEAD" });
    expect(response, `${method} ${target}: llegó una respuesta`).not.toBeNull();
    const { status, headers } = response as NonNullable<typeof response>;
    return { status, headers: Object.entries(headers).map(([name, value]) => ({ name, value })) };
  } finally {
    await connection.close();
  }
}

interface Probe {
  /** Qué tipo de respuesta es. */
  name: string;
  /** El estado que debe tener: si no lo tiene, la prueba mide otra cosa. */
  status: number;
  send: Send;
}

const PROBES: Probe[] = [
  // La página y los recursos estáticos
  { name: "la página (GET /)", status: 200, send: (r) => viaRequest(r, "/") },
  { name: "la página (HEAD /)", status: 200, send: (r) => viaRequest(r, "/", { method: "HEAD" }) },
  { name: "la página con consulta", status: 200, send: (r) => viaRequest(r, "/?x=1") },
  { name: "un recurso estático: la hoja de estilos", status: 200, send: (r, res) => viaRequest(r, res.stylesheet) },
  { name: "un recurso estático: un script", status: 200, send: (r, res) => viaRequest(r, res.script) },
  { name: "un recurso estático: la tipografía", status: 200, send: (r, res) => viaRequest(r, res.font) },
  { name: "un icono de la aplicación", status: 200, send: (r) => viaRequest(r, "/favicon.ico") },
  // La API
  { name: "la API: búsqueda (GET)", status: 200, send: (r) => viaRequest(r, "/api/cities?query=cordoba") },
  { name: "la API: clima actual (GET)", status: 200, send: (r) => viaRequest(r, `/api/current-weather?${CORDOBA}`) },
  { name: "la API: pronóstico (GET)", status: 200, send: (r) => viaRequest(r, `/api/daily-forecast?${CORDOBA}`) },
  {
    name: "la API: ubicación (POST)",
    status: 200,
    send: (r) => viaRequest(r, "/api/nearest-city", { method: "POST", headers: { "content-type": "application/json" }, data: LOCATION }),
  },
  { name: "la API: OPTIONS", status: 204, send: (r) => viaRequest(r, "/api/cities", { method: "OPTIONS" }) },
  // 400
  { name: "un 400 de la API (consulta mal codificada)", status: 400, send: (r) => viaRequest(r, "/api/cities?query=%ZZ") },
  {
    name: "un 400 de la API (contenido que no es JSON)",
    status: 400,
    send: (r) => viaRequest(r, "/api/nearest-city", { method: "POST", headers: { "content-type": "application/json" }, data: "no es json" }),
  },
  // 404
  { name: "un 404 de página", status: 404, send: (r) => viaRequest(r, "/no-existe") },
  { name: "un 404 de API", status: 404, send: (r) => viaRequest(r, "/api/no-existe") },
  { name: "un 404 de API (barra final)", status: 404, send: (r) => viaRequest(r, "/api/no-existe/") },
  { name: "un 404 de API (camino mal codificado)", status: 404, send: (_r, _res, port) => viaSocket(port, "GET", "/api/%ZZ") },
  { name: "un 404 de un recurso estático inexistente", status: 404, send: (r) => viaRequest(r, "/_next/static/chunks/no-existe.js") },
  { name: "un 404 con el destino `*`", status: 404, send: (_r, _res, port) => viaSocket(port, "GET", "*") },
  // 405
  { name: "un 405 de página (POST /)", status: 405, send: (r) => viaRequest(r, "/", { method: "POST" }) },
  { name: "un 405 de API (DELETE)", status: 405, send: (r) => viaRequest(r, "/api/cities?query=cordoba", { method: "DELETE" }) },
  { name: "un 405 de API (GET a la ubicación)", status: 405, send: (r) => viaRequest(r, "/api/nearest-city") },
  { name: "un 405 de un recurso estático (POST)", status: 405, send: (r, res) => viaRequest(r, res.stylesheet, { method: "POST" }) },
  // 413 y 415
  {
    name: "un 413 (contenido de más de 1024 bytes)",
    status: 413,
    send: (r) => viaRequest(r, "/api/nearest-city", { method: "POST", headers: { "content-type": "application/json" }, data: Buffer.from(" ".repeat(2000)) }),
  },
  {
    name: "un 415 (contenido que no es JSON)",
    status: 415,
    send: (r) => viaRequest(r, "/api/nearest-city", { method: "POST", headers: { "content-type": "text/plain" }, data: LOCATION }),
  },
  // Redirecciones
  { name: "una redirección de página (barra final)", status: 308, send: (r) => viaRequest(r, "/no-existe/") },
  { name: "una redirección de página (barras repetidas)", status: 308, send: (_r, _res, port) => viaSocket(port, "GET", "//") },
];

/** El primer camino estático con esa extensión que enlaza la página. */
async function resourcesOf(request: APIRequestContext): Promise<Resources> {
  const html = await (await request.get("/")).text();
  const find = (extension: string): string => {
    const found = new RegExp(`/_next/static/[^"'\\s\\\\]+\\.${extension}`).exec(html);
    expect(found, `la página enlaza un recurso .${extension}`).not.toBeNull();
    return (found as RegExpExecArray)[0];
  };
  return { stylesheet: find("css"), script: find("js"), font: find("woff2") };
}

for (const probe of PROBES) {
  test(`${probe.name}: lleva las cinco cabeceras con los valores exactos (005, FR-031, FR-032, FR-033, FR-034, FR-035, FR-036, FR-038)`, async ({
    request,
    baseURL,
  }) => {
    const response = await probe.send(request, await resourcesOf(request), portOf(baseURL));

    expect(response.status, "estado de la respuesta que se mide").toBe(probe.status);
    for (const [name, expected] of Object.entries(PROTECTIONS)) {
      const values = response.headers.filter((header) => header.name === name).map((header) => header.value);
      expect.soft(values, `cabecera ${name}: una sola, con el valor de research R7`).toEqual([expected]);
    }
  });

  test(`${probe.name}: ninguna cabecera identifica el producto ni su versión (005, FR-037, FR-038)`, async ({
    request,
    baseURL,
  }) => {
    const response = await probe.send(request, await resourcesOf(request), portOf(baseURL));

    expect(response.status, "estado de la respuesta que se mide").toBe(probe.status);
    const names = response.headers.map((header) => header.name);
    expect.soft(names.filter((name) => PRODUCT_HEADERS.includes(name)), "cabeceras de producto").toEqual([]);
    for (const { name, value } of response.headers) {
      expect.soft(value, `valor de la cabecera ${name}`).not.toMatch(PRODUCT_NAMES);
    }
  });
}

function portOf(baseURL: string | undefined): number {
  return Number(new URL(baseURL ?? "http://127.0.0.1:3100").port);
}

// ---------------------------------------------------------------------------------------------
// Las respuestas de la API no se guardan (005, US8, FR-071)
// ---------------------------------------------------------------------------------------------

/** Las respuestas de `/api/*` de la lista anterior: las de las cuatro operaciones y los rechazos de la guarda. */
const API_PROBES = PROBES.filter((probe) => /^(la API|un 400 de la API|un 404 de API|un 405 de API|un 413|un 415)/.test(probe.name));

/**
 * Los errores que el proxy entrega cuando falla el backend o un proveedor, con los textos y ciudades del backend
 * simulado que ninguna otra prueba cuenta (`tests/e2e/mock-backend.mts`): Resistencia (clima 502), Paraná
 * (pronóstico 502), búsquedas "error...", "saturad..." y "lent..." (502, 503 y, pasados los 5 s del proxy, 504)
 * y una ubicación sin ciudad cerca (404).
 */
const API_ERRORS: Probe[] = [
  { name: "la API: búsqueda con el proveedor caído", status: 502, send: (r) => viaRequest(r, "/api/cities?query=errorprotecciones") },
  { name: "la API: clima con el proveedor caído", status: 502, send: (r) => viaRequest(r, "/api/current-weather?latitude=-27.46056&longitude=-58.98389") },
  { name: "la API: pronóstico con el proveedor caído", status: 502, send: (r) => viaRequest(r, "/api/daily-forecast?latitude=-31.73197&longitude=-60.5238") },
  { name: "la API: búsqueda con el servicio saturado", status: 503, send: (r) => viaRequest(r, "/api/cities?query=saturadoprotecciones") },
  { name: "la API: búsqueda con tiempo agotado", status: 504, send: (r) => viaRequest(r, `/api/cities?query=lentoprotecciones${Date.now()}`) },
  {
    name: "la API: ubicación sin ciudad cerca",
    status: 404,
    send: (r) => viaRequest(r, "/api/nearest-city", { method: "POST", headers: { "content-type": "application/json" }, data: '{"latitude":1,"longitude":1}' }),
  },
];

for (const probe of [...API_PROBES, ...API_ERRORS]) {
  test(`${probe.name}: lleva Cache-Control: no-store, una sola vez (005, FR-071)`, async ({ request, baseURL }) => {
    const response = await probe.send(request, await resourcesOf(request), portOf(baseURL));

    expect(response.status, "estado de la respuesta que se mide").toBe(probe.status);
    const values = response.headers.filter((header) => header.name === "cache-control").map((header) => header.value);
    expect(values, "cabecera cache-control").toEqual(["no-store"]);
  });
}

test("las pruebas de no-store cubren las cuatro operaciones, sus errores y los rechazos de la guarda (005, FR-071)", () => {
  const statuses = new Set([...API_PROBES, ...API_ERRORS].map((probe) => probe.status));
  expect([...statuses].sort()).toEqual([200, 204, 400, 404, 405, 413, 415, 502, 503, 504]);
  expect(API_PROBES.length, "las respuestas de la API de la lista de cabeceras").toBeGreaterThanOrEqual(14);
});

// ---------------------------------------------------------------------------------------------
// El navegador con la política en vigor
// ---------------------------------------------------------------------------------------------

test("la página que recibe el navegador lleva las cinco cabeceras y se carga sin avisos de política (005, FR-031, FR-032, FR-033, FR-034, FR-035, FR-036, SC-007)", async ({
  page,
}) => {
  const response = await page.goto("/");

  expect(response, "la navegación recibió respuesta").not.toBeNull();
  const received = (response as NonNullable<typeof response>).headers();
  for (const [name, expected] of Object.entries(PROTECTIONS)) {
    expect.soft(received[name], `cabecera ${name}`).toBe(expected);
  }
  await expect(page.getByLabel("Buscar ciudad")).toBeVisible();
  // `./policy` falla la prueba si el navegador informó algún incumplimiento al cargarla.
});

test("el navegador no carga imágenes, scripts ni conexiones de otro origen (005, FR-031)", async ({ page, policy }) => {
  await page.route(`${OTHER_SITE}/**`, (route) => route.abort());
  await page.goto("/");

  const connection = await page.evaluate(async (site) => {
    try {
      await fetch(`${site}/datos`);
      return "permitida";
    } catch {
      return "bloqueada";
    }
  }, OTHER_SITE);
  await page.evaluate((site) => {
    const image = document.createElement("img");
    image.src = `${site}/imagen.png`;
    document.body.append(image);
    const script = document.createElement("script");
    script.src = `${site}/script.js`;
    document.body.append(script);
  }, OTHER_SITE);

  await expect.poll(() => policy.violations().length, "avisos del navegador").toBeGreaterThanOrEqual(3);
  const directives = policy.takeAll().map((violation) => violation.directive).sort();
  expect(directives).toEqual(["connect-src", "img-src", "script-src-elem"]);
  expect(connection).toBe("bloqueada");
});

test("un estilo en línea escrito en el HTML se bloquea: la política no relaja los estilos (005, FR-031, FR-039)", async ({
  page,
  policy,
}) => {
  await page.goto("/");

  await page.evaluate(() => {
    document.body.insertAdjacentHTML("beforeend", '<p id="sonda-estilo" style="color: red">sonda</p>');
  });

  await expect.poll(() => policy.violations().length, "avisos del navegador").toBeGreaterThanOrEqual(1);
  const directives = policy.takeAll().map((violation) => violation.directive);
  expect(directives).toContain("style-src-attr");
  const colour = await page.locator("#sonda-estilo").evaluate((element) => getComputedStyle(element).color);
  expect(colour, "el estilo bloqueado no se aplicó").not.toBe("rgb(255, 0, 0)");
});

test("la única relajación es la de los scripts en línea: se ejecutan, y eval sigue bloqueado (005, FR-039)", async ({
  page,
  policy,
}) => {
  await page.goto("/");

  const inline = await page.evaluate(() => {
    const script = document.createElement("script");
    script.textContent = "document.documentElement.dataset.sondaScript = 'ejecutado'";
    document.head.append(script);
    return document.documentElement.dataset.sondaScript ?? "no se ejecutó";
  });
  expect(inline, "un script en línea se ejecuta").toBe("ejecutado");
  expect(policy.violations(), "un script en línea no es un incumplimiento").toEqual([]);

  // `eval` desde un script de la propia página, ya fuera de la llamada de `evaluate`: dentro de ella el
  // navegador de pruebas permite `eval` aunque la política lo bloquee.
  await page.evaluate(() => {
    const script = document.createElement("script");
    script.textContent =
      "setTimeout(function () {" +
      "  try { document.documentElement.dataset.sondaEval = String(eval('40 + 2')); }" +
      "  catch (error) { document.documentElement.dataset.sondaEval = error.name; }" +
      "}, 0);";
    document.head.append(script);
  });
  await expect(page.locator("html"), "eval no se admite en producción").toHaveAttribute("data-sonda-eval", "EvalError");
  expect(policy.takeAll().map((violation) => violation.directive)).toEqual(["script-src"]);
});

test("la página permite la geolocalización solo a su propio origen y desactiva la cámara y el micrófono (005, FR-035, FR-036)", async ({
  page,
}) => {
  await page.goto("/");

  interface PermissionsPolicy {
    allowsFeature(feature: string, origin?: string): boolean;
  }
  const allowed = await page.evaluate((site) => {
    // Chromium la expone como `featurePolicy` (el nombre anterior de la Permissions Policy).
    const policy = (document as unknown as { featurePolicy: PermissionsPolicy }).featurePolicy;
    return {
      geolocation: policy.allowsFeature("geolocation"),
      geolocationElsewhere: policy.allowsFeature("geolocation", site),
      camera: policy.allowsFeature("camera"),
      microphone: policy.allowsFeature("microphone"),
    };
  }, OTHER_SITE);

  expect(allowed).toEqual({ geolocation: true, geolocationElsewhere: false, camera: false, microphone: false });
});

// ---------------------------------------------------------------------------------------------
// Marcos
// ---------------------------------------------------------------------------------------------

test("otro origen no puede mostrar la página en un marco (005, FR-032)", async ({ page, baseURL }) => {
  const appUrl = new URL("/", baseURL).toString();
  // El sitio ajeno es otro servidor de esta máquina (otro puerto, así que otro origen): el navegador solo
  // alcanza lo que está en su propia red, y una página servida por la prueba misma no sale a ninguna.
  const otherSite = createServer((_request, response) => {
    response.setHeader("content-type", "text/html; charset=utf-8");
    response.end(`<!doctype html><title>otro sitio</title><iframe src="${appUrl}" width="320" height="600"></iframe>`);
  });
  await new Promise<void>((resolve) => otherSite.listen(0, "127.0.0.1", resolve));
  try {
    const { port } = otherSite.address() as AddressInfo;
    expect(String(port), "el sitio ajeno es otro origen").not.toBe(new URL(appUrl).port);
    const answered = page.waitForResponse((response) => response.url() === appUrl);

    await page.goto(`http://127.0.0.1:${port}/`);

    // La petición llegó a la aplicación y fue ella quien respondió: lo que falla es mostrarla.
    expect((await answered).status(), "el servidor sí respondió la petición del marco").toBe(200);
    const frames = page.frames().filter((frame) => frame !== page.mainFrame());
    expect(frames, "el sitio ajeno tiene un marco").toHaveLength(1);
    await expect(frames[0].getByLabel("Buscar ciudad"), "la página no se muestra dentro del marco").toHaveCount(0);
    expect(frames[0].url(), "el marco no llegó a mostrar la aplicación").not.toBe(appUrl);
  } finally {
    otherSite.closeAllConnections();
    await new Promise((resolve) => otherSite.close(resolve));
  }
});

test("el detector de incumplimientos registra un estilo en línea bloqueado y lo retira al declararlo (005, FR-031, SC-007)", async ({
  page,
  baseURL,
  policy,
}) => {
  // Una página de sonda con una política estricta, servida por el propio navegador (no por la aplicación):
  // comprueba el detector de `./policy`, no el código que se prueba.
  const probe = new URL("/sonda-de-politica", baseURL).toString();
  await page.route(probe, (route) =>
    route.fulfill({
      contentType: "text/html; charset=utf-8",
      headers: { "content-security-policy": "default-src 'self'; style-src 'self'" },
      body: '<!doctype html><title>sonda</title><p style="color: red">sonda</p>',
    }),
  );

  await page.goto(probe);

  await expect.poll(() => policy.violations().length, "avisos registrados").toBe(1);
  expect(policy.takeAll().map((violation) => violation.directive)).toEqual(["style-src-attr"]);
  expect(policy.violations(), "declarado, ya no queda pendiente").toEqual([]);
});
