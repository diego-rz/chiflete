import { expect, test, type BrowserContext, type Locator, type Page, type Route } from "@playwright/test";
import type { components } from "../../src/lib/api-types";
import { expectMobileFriendly } from "./mobile";

/**
 * Servicio saturado (005, US1). El backend responde 503 con el código SERVICE_BUSY cuando un
 * proveedor llegó a su tope (FR-009); la pantalla lo explica con su propio texto en el lugar del
 * error de cada operación (FR-014), conserva las mismas formas de reintentar (FR-015), no reintenta
 * sola (FR-016), lo anuncia como alerta (FR-018) y se lee entero a 320 px (FR-019).
 *
 * Las ciudades y los textos saturados vienen del backend simulado (tests/e2e/mock-backend.mts):
 *   - búsqueda "saturad...": responde 503 SERVICE_BUSY;
 *   - búsqueda "vill...": su segunda tanda ("Ver más resultados") responde 503 SERVICE_BUSY;
 *   - Rawson: clima actual y pronóstico saturados; Puerto Madryn: solo el pronóstico;
 *   - ubicaciones (15,5; 20,5) y (15,6; 20,6): saturadas;
 *   - búsqueda "lento..." y clima de Zapala: responden tarde, y el backend anota si el cliente cortó.
 * Lo que NO es saturación (502, 504, un 503 sin ese código) se provoca con `page.route`.
 */

const BUSY = "El servicio está saturado. Inténtalo de nuevo más tarde.";
const INTERNAL = "Error interno";
const FORECAST_ERROR = "No se pudo cargar el pronóstico";
const MOCK_BACKEND = "http://127.0.0.1:4010";
/** Espera para comprobar que NO llega otra petición (FR-016): no hay otro hecho que observar. */
const QUIET_MS = 1500;

type ErrorBody = components["schemas"]["Error"];

interface Stats {
  received: Record<string, number>;
  cancelled: Record<string, number>;
}

async function stats(): Promise<Stats> {
  const response = await fetch(`${MOCK_BACKEND}/__stats`);
  return (await response.json()) as Stats;
}

/** Peticiones que recibió el backend simulado cuya clave empieza por `prefix` (método, ruta y consulta). */
async function receivedBy(prefix: string): Promise<number> {
  const { received } = await stats();
  return Object.entries(received)
    .filter(([key]) => key.startsWith(prefix))
    .reduce((total, [, n]) => total + n, 0);
}

async function cancelledBy(prefix: string): Promise<number> {
  const { cancelled } = await stats();
  return Object.entries(cancelled)
    .filter(([key]) => key.startsWith(prefix))
    .reduce((total, [, n]) => total + n, 0);
}

const RAWSON = "latitude=-43.30016&longitude=-65.10228";
const MADRYN = "latitude=-42.76921&longitude=-65.03851";
const ZAPALA = "latitude=-38.89905&longitude=-70.05437";
const weatherOf = (coordinates: string) => `GET /api/v1/current-weather?${coordinates}`;
const forecastOf = (coordinates: string) => `GET /api/v1/daily-forecast?${coordinates}`;

async function shareLocation(context: BrowserContext, location: { latitude: number; longitude: number }) {
  await context.grantPermissions(["geolocation"]);
  await context.setGeolocation(location);
}

/** Ubicaciones que el backend simulado responde saturadas; cada prueba usa la suya para que sus cuentas no se mezclen. */
const BUSY_LOCATION = { latitude: 15.5, longitude: 20.5 };
const OTHER_BUSY_LOCATION = { latitude: 15.6, longitude: 20.6 };
const CORDOBA = { latitude: -31.4167, longitude: -64.1833 };

function locateButton(page: Page) {
  return page.getByRole("button", { name: "Usar mi ubicación" });
}

async function choose(page: Page, query: string, name: string) {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByRole("button", { name: new RegExp(`^${name}`) }).first().click();
}

function results(page: Page) {
  return page.getByRole("list").getByRole("button");
}

function forecastSection(page: Page) {
  return page.getByRole("region", { name: "Próximos días" });
}

/** Las alertas de la pantalla: las de `main`, sin el anunciador de rutas de Next.js, que siempre existe y está vacío. */
function alerts(page: Page) {
  return page.getByRole("main").getByRole("alert");
}

/** Las alertas con el mensaje de saturación: las que ocupan el lugar del error (FR-018). */
function busyAlerts(page: Page) {
  return alerts(page).filter({ hasText: BUSY });
}

/** El mensaje se lee completo y dentro de los 320 px (FR-019), además de que no haya scroll horizontal. */
async function expectReadable(message: Locator) {
  await expect(message).toBeVisible();
  const box = await message.boundingBox();
  expect(box, "la alerta tiene caja").not.toBeNull();
  expect(box!.x).toBeGreaterThanOrEqual(0);
  expect(box!.x + box!.width).toBeLessThanOrEqual(320);
  const clipped = await message.evaluate((element) => element.scrollWidth > element.clientWidth);
  expect(clipped, "el texto no queda recortado").toBe(false);
}

/** Hace fallar `pattern` con `status` y `body` mientras `failing()` sea verdadero. */
async function failWhile(page: Page, pattern: string, status: number, body: ErrorBody, failing: () => boolean) {
  await page.route(pattern, (route) =>
    failing()
      ? route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body) })
      : route.continue(),
  );
}

const busyBody = { code: "SERVICE_BUSY" } satisfies ErrorBody;

test.describe("la búsqueda", () => {
  test("saturada muestra el mensaje en su lugar, como alerta y legible a 320 px (005, FR-014, FR-018, FR-019)", async ({
    page,
  }) => {
    await page.goto("/");
    const key = "GET /api/v1/cities?query=saturado&";
    const before = await receivedBy(key);

    await page.getByLabel("Buscar ciudad").fill("saturado");

    const alert = alerts(page);
    await expect(alert).toHaveText(BUSY);
    await expect(alert).toHaveCount(1);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(page.getByRole("list")).toHaveCount(0);
    await expect(page.getByTestId("search-results")).toContainText(BUSY);
    await expectReadable(alert);
    await expectMobileFriendly(page);
    expect((await receivedBy(key)) - before).toBe(1);
  });

  test("saturada no se reintenta sola: sin acción de la persona no hay más peticiones (005, FR-016)", async ({
    page,
  }) => {
    const requests: string[] = [];
    page.on("request", (request) => {
      if (new URL(request.url()).pathname === "/api/cities") requests.push(request.url());
    });
    await page.goto("/");
    const key = "GET /api/v1/cities?query=saturada&";
    const before = await receivedBy(key);

    await page.getByLabel("Buscar ciudad").fill("saturada");
    await expect(alerts(page)).toHaveText(BUSY);
    await page.waitForTimeout(QUIET_MS);

    expect(requests).toHaveLength(1);
    expect((await receivedBy(key)) - before).toBe(1);
    await expect(alerts(page)).toHaveText(BUSY);
  });

  test("tras la saturación, la siguiente búsqueda funciona y quita el mensaje (005, FR-015)", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Buscar ciudad").fill("saturadas");
    await expect(alerts(page)).toHaveText(BUSY);

    await page.getByLabel("Buscar ciudad").fill("cordoba");

    await expect(results(page)).toHaveCount(5);
    await expect(busyAlerts(page)).toHaveCount(0);
    await expect(alerts(page)).toHaveCount(0);
  });

  test("Ver más resultados saturado conserva la lista, avisa debajo y deja reintentar (005, FR-014, FR-015, FR-018, FR-019)", async ({
    page,
  }) => {
    await page.goto("/");
    await page.getByLabel("Buscar ciudad").fill("villa");
    await expect(results(page)).toHaveCount(5);
    const loadMore = page.getByRole("button", { name: "Ver más resultados" });
    const key = "GET /api/v1/cities?query=villa&offset=5";
    const before = await receivedBy(key);

    await loadMore.click();

    const alert = busyAlerts(page);
    await expect(alert).toHaveCount(1);
    await expect(alert).toHaveText(BUSY);
    await expect(alerts(page)).toHaveCount(1);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(results(page)).toHaveCount(5);
    await expect(loadMore).toBeVisible();
    await expect(loadMore).toBeEnabled();
    await expectReadable(alert);
    await expectMobileFriendly(page);

    // Sin acción de la persona no hay otra petición (FR-016); al pulsar de nuevo, sí.
    await page.waitForTimeout(QUIET_MS);
    expect((await receivedBy(key)) - before).toBe(1);
    await loadMore.click();
    await expect.poll(async () => (await receivedBy(key)) - before).toBe(2);
    await expect(busyAlerts(page)).toHaveCount(1);
    await expect(results(page)).toHaveCount(5);
  });

  test("Ver más resultados saturado y una nueva búsqueda: se va el mensaje y vuelve la lista completa (005, FR-015)", async ({
    page,
  }) => {
    await page.goto("/");
    await page.getByLabel("Buscar ciudad").fill("vill");
    await expect(results(page)).toHaveCount(5);
    await page.getByRole("button", { name: "Ver más resultados" }).click();
    await expect(busyAlerts(page)).toHaveCount(1);

    await page.getByLabel("Buscar ciudad").fill("cordoba");

    await expect(results(page)).toHaveCount(5);
    await expect(alerts(page)).toHaveCount(0);
  });
});

test.describe("la ubicación", () => {
  test("saturada muestra el mensaje, sin ficha, y el botón permite volver a intentarlo (005, FR-014, FR-015, FR-016, FR-018, FR-019)", async ({
    page,
    context,
  }) => {
    await shareLocation(context, BUSY_LOCATION);
    await page.goto("/");
    const key = "POST /api/v1/nearest-city 15.5,20.5";
    const before = await receivedBy(key);

    await locateButton(page).click();

    const alert = alerts(page);
    await expect(alert).toHaveText(BUSY);
    await expect(alert).toHaveCount(1);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(page.getByRole("region")).toHaveCount(0);
    await expect(locateButton(page)).toBeVisible();
    await expect(locateButton(page)).toBeEnabled();
    await expectReadable(alert);
    await expectMobileFriendly(page);

    await page.waitForTimeout(QUIET_MS);
    expect((await receivedBy(key)) - before).toBe(1);
    await locateButton(page).click();
    await expect.poll(async () => (await receivedBy(key)) - before).toBe(2);
    await expect(alerts(page)).toHaveText(BUSY);
  });

  test("saturada y luego escribir: se va el mensaje y la búsqueda funciona (005, FR-015)", async ({ page, context }) => {
    await shareLocation(context, OTHER_BUSY_LOCATION);
    await page.goto("/");
    await locateButton(page).click();
    await expect(alerts(page)).toHaveText(BUSY);

    await page.getByLabel("Buscar ciudad").fill("cordoba");

    await expect(alerts(page)).toHaveCount(0);
    await expect(results(page)).toHaveCount(5);
  });
});

test.describe("la ficha del clima y el pronóstico", () => {
  test("Rawson: el clima y el pronóstico saturados muestran el mensaje, cada uno en su lugar y con su forma de reintentar (005, FR-014, FR-015, FR-018, FR-019)", async ({
    page,
  }) => {
    await page.goto("/");
    const weatherBefore = await receivedBy(weatherOf(RAWSON));
    const forecastBefore = await receivedBy(forecastOf(RAWSON));

    await choose(page, "rawson", "Rawson");

    const card = page.getByRole("region", { name: "Rawson" });
    const section = forecastSection(page);
    await expect(card.getByRole("alert")).toHaveText(BUSY);
    await expect(section.getByRole("alert")).toHaveText(BUSY);
    await expect(alerts(page)).toHaveCount(2);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(page.getByText(FORECAST_ERROR)).toHaveCount(0);
    await expect(card).not.toContainText("°C");
    await expect(card.getByRole("button", { name: "Actualizar" })).toBeVisible();
    await expect(section.getByRole("button", { name: "Reintentar" })).toBeVisible();
    await expectReadable(card.getByRole("alert"));
    await expectReadable(section.getByRole("alert"));
    await expectMobileFriendly(page);

    // Sin acción de la persona no hay más peticiones (FR-016).
    await page.waitForTimeout(QUIET_MS);
    expect((await receivedBy(weatherOf(RAWSON))) - weatherBefore).toBe(1);
    expect((await receivedBy(forecastOf(RAWSON))) - forecastBefore).toBe(1);

    // "Reintentar" vuelve a pedir solo el pronóstico; "Actualizar", las dos cosas (004, FR-021).
    await section.getByRole("button", { name: "Reintentar" }).click();
    await expect.poll(async () => (await receivedBy(forecastOf(RAWSON))) - forecastBefore).toBe(2);
    expect((await receivedBy(weatherOf(RAWSON))) - weatherBefore).toBe(1);

    await card.getByRole("button", { name: "Actualizar" }).click();
    await expect.poll(async () => (await receivedBy(weatherOf(RAWSON))) - weatherBefore).toBe(2);
    await expect.poll(async () => (await receivedBy(forecastOf(RAWSON))) - forecastBefore).toBe(3);
    await expect(alerts(page)).toHaveCount(2);
    await expect(busyAlerts(page)).toHaveCount(2);
  });

  test("Puerto Madryn: con solo el pronóstico saturado, la ficha sigue completa (005, FR-014, FR-015, FR-018, FR-019)", async ({
    page,
  }) => {
    await page.goto("/");
    const forecastBefore = await receivedBy(forecastOf(MADRYN));

    await choose(page, "puerto", "Puerto Madryn");

    const card = page.getByRole("region", { name: "Puerto Madryn" });
    const section = forecastSection(page);
    await expect(card).toContainText("Hora de observación");
    await expect(card.getByRole("alert")).toHaveCount(0);
    await expect(section.getByRole("alert")).toHaveText(BUSY);
    await expect(alerts(page)).toHaveCount(1);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(page.getByText(FORECAST_ERROR)).toHaveCount(0);
    await expect(section.getByRole("listitem")).toHaveCount(0);
    await expectReadable(section.getByRole("alert"));
    await expectMobileFriendly(page);

    await page.waitForTimeout(QUIET_MS);
    expect((await receivedBy(forecastOf(MADRYN))) - forecastBefore).toBe(1);
    await section.getByRole("button", { name: "Reintentar" }).click();
    await expect.poll(async () => (await receivedBy(forecastOf(MADRYN))) - forecastBefore).toBe(2);
    await expect(section.getByRole("alert")).toHaveText(BUSY);
  });

  test("clima saturado y pronóstico normal: la ficha avisa y Actualizar recupera los datos (005, FR-014, FR-015, FR-018)", async ({
    page,
  }) => {
    let busy = true;
    await failWhile(page, "**/api/current-weather**", 503, busyBody, () => busy);
    await page.goto("/");

    await choose(page, "cordoba", "Córdoba");

    const card = page.getByRole("region", { name: "Córdoba" });
    await expect(card.getByRole("alert")).toHaveText(BUSY);
    await expect(page.getByText(INTERNAL)).toHaveCount(0);
    await expect(forecastSection(page).getByRole("listitem")).toHaveCount(7);
    await expect(alerts(page)).toHaveCount(1);
    await expectMobileFriendly(page);

    busy = false;
    await card.getByRole("button", { name: "Actualizar" }).click();

    await expect(card).toContainText("20,8 °C");
    await expect(alerts(page)).toHaveCount(0);
  });

  test("pronóstico saturado y clima normal: Reintentar recupera el pronóstico y deja la ficha intacta (005, FR-014, FR-015, FR-018)", async ({
    page,
  }) => {
    let busy = true;
    await failWhile(page, "**/api/daily-forecast**", 503, busyBody, () => busy);
    await page.goto("/");

    await choose(page, "cordoba", "Córdoba");

    const card = page.getByRole("region", { name: "Córdoba" });
    const section = forecastSection(page);
    await expect(card).toContainText("20,8 °C");
    await expect(section.getByRole("alert")).toHaveText(BUSY);
    await expect(page.getByText(FORECAST_ERROR)).toHaveCount(0);

    busy = false;
    await section.getByRole("button", { name: "Reintentar" }).click();

    await expect(section.getByRole("listitem")).toHaveCount(7);
    await expect(alerts(page)).toHaveCount(0);
    await expect(card).toContainText("20,8 °C");
  });
});

/**
 * Solo un 503 con el código SERVICE_BUSY es saturación (005, SC-002). Cualquier otro fallo
 * conserva el mensaje de siempre en cada lugar.
 */
interface NotBusy {
  name: string;
  respond: (route: Route) => Promise<void>;
}

const json = (status: number, body: ErrorBody): NotBusy["respond"] => (route) =>
  route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body) });

const notBusy: NotBusy[] = [
  { name: "502", respond: json(502, { code: "PROVIDER_UNAVAILABLE" }) },
  { name: "504", respond: json(504, { code: "PROVIDER_TIMEOUT" }) },
  { name: "503 sin el código de saturación", respond: json(503, { code: "PROVIDER_UNAVAILABLE" }) },
  {
    name: "503 con un cuerpo que no es JSON",
    respond: (route) => route.fulfill({ status: 503, contentType: "text/plain", body: "Service Unavailable" }),
  },
  { name: "502 con el código de saturación", respond: json(502, { code: "SERVICE_BUSY" }) },
  { name: "conexión cortada", respond: (route) => route.abort("failed") },
];

for (const failure of notBusy) {
  test.describe(`${failure.name} no es saturación`, () => {
    test(`búsqueda: Error interno (005, FR-014, SC-002)`, async ({ page }) => {
      await page.route("**/api/cities**", failure.respond);
      await page.goto("/");

      await page.getByLabel("Buscar ciudad").fill("cordoba");

      await expect(alerts(page)).toHaveText(INTERNAL);
      await expect(page.getByText(BUSY)).toHaveCount(0);
      await expectMobileFriendly(page);
    });

    test(`Ver más resultados: Error interno debajo de la lista (005, FR-014, SC-002)`, async ({ page }) => {
      await page.route("**/api/cities?*offset=5*", failure.respond);
      await page.goto("/");
      await page.getByLabel("Buscar ciudad").fill("san");
      await expect(results(page)).toHaveCount(5);

      await page.getByRole("button", { name: "Ver más resultados" }).click();

      await expect(alerts(page)).toHaveText(INTERNAL);
      await expect(page.getByText(BUSY)).toHaveCount(0);
      await expect(results(page)).toHaveCount(5);
      await expectMobileFriendly(page);
    });

    test(`ubicación: Error interno (005, FR-014, SC-002)`, async ({ page, context }) => {
      await shareLocation(context, CORDOBA);
      await page.route("**/api/nearest-city", failure.respond);
      await page.goto("/");

      await locateButton(page).click();

      await expect(alerts(page)).toHaveText(INTERNAL);
      await expect(page.getByText(BUSY)).toHaveCount(0);
      await expectMobileFriendly(page);
    });

    test(`ficha del clima: Error interno (005, FR-014, SC-002)`, async ({ page }) => {
      await page.route("**/api/current-weather**", failure.respond);
      await page.goto("/");

      await choose(page, "cordoba", "Córdoba");

      await expect(page.getByRole("region", { name: "Córdoba" }).getByRole("alert")).toHaveText(INTERNAL);
      await expect(page.getByText(BUSY)).toHaveCount(0);
      await expectMobileFriendly(page);
    });

    test(`pronóstico: el mensaje propio del pronóstico (005, FR-014, SC-002)`, async ({ page }) => {
      await page.route("**/api/daily-forecast**", failure.respond);
      await page.goto("/");

      await choose(page, "cordoba", "Córdoba");

      await expect(forecastSection(page).getByRole("alert")).toHaveText(FORECAST_ERROR);
      await expect(page.getByText(BUSY)).toHaveCount(0);
      await expectMobileFriendly(page);
    });
  });
}

test.describe("el cliente abandona", () => {
  test("al escribir otra búsqueda se corta la llamada de la anterior al backend, sin mostrar un error (005, FR-011)", async ({
    page,
  }) => {
    await page.goto("/");
    // Un texto distinto en cada ejecución: la cuenta del backend simulado no se arrastra de otra.
    const slow = `lento${Date.now()}`;
    const key = `GET /api/v1/cities?query=${slow}`;

    await page.getByLabel("Buscar ciudad").fill(slow);
    await expect.poll(() => receivedBy(key)).toBe(1);
    expect(await cancelledBy(key)).toBe(0);

    await page.getByLabel("Buscar ciudad").fill("cordoba");

    await expect(results(page)).toHaveCount(5);
    // El proxy aborta su llamada mucho antes de sus 5 s de tiempo máximo, que también la cortarían.
    await expect.poll(() => cancelledBy(key), { timeout: 3000 }).toBe(1);
    await expect(alerts(page)).toHaveCount(0);
  });

  test("al elegir otra ciudad se corta la llamada del clima de la anterior al backend (005, FR-011)", async ({
    page,
  }) => {
    await page.goto("/");
    const key = weatherOf(ZAPALA);
    const before = await receivedBy(key);
    const cancelledBefore = await cancelledBy(key);

    await page.getByLabel("Buscar ciudad").fill("zapala");
    await page.getByRole("button", { name: /^Zapala/ }).first().click();
    await expect.poll(async () => (await receivedBy(key)) - before).toBe(1);
    expect((await cancelledBy(key)) - cancelledBefore).toBe(0);

    await choose(page, "cordoba", "Córdoba");

    await expect(page.getByRole("region", { name: "Córdoba" })).toContainText("20,8 °C");
    await expect.poll(async () => (await cancelledBy(key)) - cancelledBefore, { timeout: 3000 }).toBe(1);
    await expect(alerts(page)).toHaveCount(0);
  });
});
