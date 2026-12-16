import type { BrowserContext, Locator, Page, Request } from "@playwright/test";
import type { components } from "../../src/lib/api-types";
import { expectMobileFriendly } from "./mobile";
import { expect, test } from "./policy";

/**
 * El clima y el pronóstico guardados por el backend (005, US8). El backend puede responder, a "Actualizar",
 * a "Reintentar", a la elección de una ciudad y a la identificación por ubicación, con una respuesta que
 * obtuvo hasta 5 minutos antes (FR-069): la pantalla la acepta como cualquier otra, sin mensaje, y muestra
 * la hora de la observación y no la de la entrega (FR-068). Una observación que pasa de 2 horas mientras
 * está guardada llega marcada (FR-067). Con el servicio saturado y solo el clima guardado, la ficha sale
 * completa y la sección del pronóstico muestra la saturación con "Reintentar" (escenario 8, FR-065).
 *
 * La pantalla no cambia: lo cumple desde 001 a 005 US1. Estas pruebas lo fijan con las respuestas
 * que el backend entrega con lo guardado, que se simulan con `page.route`.
 *
 * El dispositivo está en Buenos Aires (UTC-3) y en español de Argentina, así que la hora de la observación
 * se lee con sus horas y minutos: 15:40 UTC son las 12:40.
 */

test.use({ timezoneId: "America/Argentina/Buenos_Aires", locale: "es-AR" });

type CurrentWeather = components["schemas"]["CurrentWeather"];
type ErrorBody = components["schemas"]["Error"];

const BUSY = "El servicio está saturado. Inténtalo de nuevo más tarde.";
const CORDOBA = { latitude: -31.4167, longitude: -64.1833 };
const OBSERVED = "2026-12-13T15:40:00Z";
const OBSERVED_HOUR = "12:40";

/** La misma observación, entregada una y otra vez con lo guardado. */
const saved = {
  measurementSystem: "METRIC",
  observedAt: OBSERVED,
  stale: false,
  temperature: 21.3,
  precipitation: 0,
  windSpeed: 7.2,
  windDirection: 90,
  relativeHumidity: 55,
  pressure: 1012.4,
  visibility: 30,
  condition: "CLEAR",
  isDay: true,
} satisfies CurrentWeather;

const busy = { code: "SERVICE_BUSY" } satisfies ErrorBody;

async function choose(page: Page, query: string, name: string) {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByRole("button", { name: new RegExp(`^${name}`) }).first().click();
}

function forecastSection(page: Page) {
  return page.getByRole("region", { name: "Próximos días" });
}

/** La hora de la observación que muestra la ficha, con su fecha si no es de hoy. */
function observedHour(card: Locator): Locator {
  return card.locator("dt", { hasText: "Hora de observación" }).locator("xpath=following-sibling::dd[1]");
}

/** Cuenta las peticiones del navegador a una ruta de /api. */
function countRequests(page: Page, path: string): () => number {
  const seen: Request[] = [];
  page.on("request", (request) => {
    if (new URL(request.url()).pathname === path) seen.push(request);
  });
  return () => seen.length;
}

/** Responde el clima con `answer(n)` para la petición número `n` (desde 1). */
async function serveWeather(page: Page, answer: (n: number) => CurrentWeather): Promise<void> {
  let n = 0;
  await page.route("**/api/current-weather**", (route) => {
    n += 1;
    return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(answer(n)) });
  });
}

async function shareLocation(context: BrowserContext, location: { latitude: number; longitude: number }) {
  await context.grantPermissions(["geolocation"]);
  await context.setGeolocation(location);
}

test("Actualizar con la misma observación: la ficha la acepta sin mensaje y muestra su hora (005, FR-069, FR-068)", async ({
  page,
}) => {
  await serveWeather(page, () => saved);
  const weatherRequests = countRequests(page, "/api/current-weather");
  await page.goto("/");

  await choose(page, "cordoba", "Córdoba");

  const card = page.getByRole("region", { name: "Córdoba" });
  await expect(card).toContainText("21,3 °C");
  await expect(observedHour(card)).toContainText(OBSERVED_HOUR);
  const hour = await observedHour(card).innerText();
  await expectMobileFriendly(page);

  await card.getByRole("button", { name: "Actualizar" }).click();

  await expect.poll(weatherRequests, "el clima se pidió otra vez").toBe(2);
  await expect(card).toContainText("21,3 °C");
  await expect(observedHour(card)).toHaveText(hour);
  await expect(card.getByRole("alert")).toHaveCount(0);
  await expect(page.getByText("Error interno")).toHaveCount(0);
  await expect(card.getByText("Datos desactualizados")).toHaveCount(0);
  await expectMobileFriendly(page);
});

test("una observación que pasa de 2 horas mientras está guardada llega marcada y conserva su hora (005, FR-069, FR-067, FR-068)", async ({
  page,
}) => {
  await serveWeather(page, (n) => (n === 1 ? saved : { ...saved, stale: true }));
  await page.goto("/");
  await choose(page, "cordoba", "Córdoba");
  const card = page.getByRole("region", { name: "Córdoba" });
  await expect(observedHour(card)).toContainText(OBSERVED_HOUR);
  await expect(card.getByText("Datos desactualizados")).toHaveCount(0);
  const hour = await observedHour(card).innerText();

  await card.getByRole("button", { name: "Actualizar" }).click();

  await expect(card.getByText("Datos desactualizados")).toBeVisible();
  await expect(observedHour(card)).toHaveText(hour);
  await expect(card).toContainText("21,3 °C");
  await expect(card.getByRole("alert")).toHaveCount(0);
  await expectMobileFriendly(page);
});

test("identificada por ubicación, la ciudad muestra la observación guardada y Actualizar la acepta (005, FR-069, FR-068)", async ({
  page,
  context,
}) => {
  await serveWeather(page, () => saved);
  await shareLocation(context, CORDOBA);
  await page.goto("/");

  await page.getByRole("button", { name: "Usar mi ubicación" }).click();

  const card = page.getByRole("region", { name: "Córdoba" });
  await expect(card).toContainText("A 2 km de tu ubicación");
  await expect(card).toContainText("21,3 °C");
  await expect(observedHour(card)).toContainText(OBSERVED_HOUR);
  const hour = await observedHour(card).innerText();

  await card.getByRole("button", { name: "Actualizar" }).click();

  await expect(card).toContainText("21,3 °C");
  await expect(observedHour(card)).toHaveText(hour);
  await expect(card.getByRole("alert")).toHaveCount(0);
  await expect(card).toContainText("A 2 km de tu ubicación");
});

test("Reintentar y Actualizar aceptan el mismo pronóstico que ya se mostró (005, FR-069)", async ({ page }) => {
  let state: "ok" | "busy" = "ok";
  await page.route("**/api/daily-forecast**", (route) =>
    state === "busy"
      ? route.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify(busy) })
      : route.continue(),
  );
  await page.goto("/");
  await choose(page, "cordoba", "Córdoba");
  const section = forecastSection(page);
  const rows = section.getByRole("listitem");
  await expect(rows).toHaveCount(7);
  const forecast = await rows.allInnerTexts();
  const card = page.getByRole("region", { name: "Córdoba" });

  // "Actualizar" vuelve a pedir el clima y el pronóstico y recibe lo mismo.
  await card.getByRole("button", { name: "Actualizar" }).click();
  await expect(rows).toHaveCount(7);
  expect(await rows.allInnerTexts()).toEqual(forecast);
  await expect(section.getByRole("alert")).toHaveCount(0);

  // Un fallo y "Reintentar": vuelve el mismo pronóstico.
  state = "busy";
  await card.getByRole("button", { name: "Actualizar" }).click();
  await expect(section.getByRole("alert")).toHaveText(BUSY);
  state = "ok";
  await section.getByRole("button", { name: "Reintentar" }).click();

  await expect(rows).toHaveCount(7);
  expect(await rows.allInnerTexts()).toEqual(forecast);
  await expect(section.getByRole("alert")).toHaveCount(0);
  await expect(rows.nth(0)).toContainText("Hoy");
  await expectMobileFriendly(page);
});

test("con el servicio saturado y solo el clima guardado, la ficha sale completa y el pronóstico muestra la saturación y Reintentar (005, FR-065, FR-069)", async ({
  page,
}) => {
  let state: "busy" | "ok" = "busy";
  await serveWeather(page, () => saved);
  await page.route("**/api/daily-forecast**", (route) =>
    state === "busy"
      ? route.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify(busy) })
      : route.continue(),
  );
  const weatherRequests = countRequests(page, "/api/current-weather");
  const forecastRequests = countRequests(page, "/api/daily-forecast");
  await page.goto("/");

  await choose(page, "cordoba", "Córdoba");

  const card = page.getByRole("region", { name: "Córdoba" });
  const section = forecastSection(page);
  await expect(card).toContainText("21,3 °C");
  await expect(observedHour(card)).toContainText(OBSERVED_HOUR);
  await expect(card.getByRole("alert")).toHaveCount(0);
  await expect(section.getByRole("alert")).toHaveText(BUSY);
  await expect(section.getByRole("button", { name: "Reintentar" })).toBeVisible();
  await expect(section.getByRole("listitem")).toHaveCount(0);
  await expect(page.getByText("Error interno")).toHaveCount(0);
  await expect(page.getByText("No se pudo cargar el pronóstico")).toHaveCount(0);
  await expectMobileFriendly(page);

  // Sigue saturado: el mensaje queda y el clima no se toca.
  await section.getByRole("button", { name: "Reintentar" }).click();
  await expect.poll(forecastRequests, "Reintentar vuelve a pedir el pronóstico").toBe(2);
  await expect(section.getByRole("alert")).toHaveText(BUSY);
  await expect(card).toContainText("21,3 °C");

  // Deja de estar saturado: Reintentar recupera el pronóstico y deja el clima como estaba.
  state = "ok";
  await section.getByRole("button", { name: "Reintentar" }).click();

  await expect(section.getByRole("listitem")).toHaveCount(7);
  await expect(section.getByRole("alert")).toHaveCount(0);
  await expect(card).toContainText("21,3 °C");
  expect(weatherRequests(), "Reintentar no vuelve a pedir el clima").toBe(1);
  await expectMobileFriendly(page);
});
