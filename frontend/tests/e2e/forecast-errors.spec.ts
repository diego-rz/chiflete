import type { Page, Request } from "@playwright/test";
import { expect, test } from "./policy";
import { expectMobileFriendly } from "./mobile";

/**
 * Fallos independientes del clima actual y del pronóstico (004, US3). Se provocan con
 * `page.route` sobre Córdoba, como en errors.spec.ts, y con las ciudades que el backend simulado
 * hace fallar (tests/e2e/mock-backend.mts): Paraná (pronóstico), Resistencia (clima) y Formosa
 * (los dos).
 */

const FORECAST_ERROR = "No se pudo cargar el pronóstico";

async function choose(page: Page, query: string, name: string) {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByRole("button", { name: new RegExp(`^${name}`) }).first().click();
}

function forecastSection(page: Page) {
  return page.getByRole("region", { name: "Próximos días" });
}

/** Hace fallar `pattern` con `status` mientras `failing()` sea verdadero. */
async function failWhile(page: Page, pattern: string, status: number, failing: () => boolean) {
  const code = status === 504 ? "PROVIDER_TIMEOUT" : "PROVIDER_UNAVAILABLE";
  await page.route(pattern, (route) =>
    failing()
      ? route.fulfill({ status, contentType: "application/json", body: JSON.stringify({ code }) })
      : route.continue(),
  );
}

/** Cuenta las peticiones del navegador a una ruta de /api. */
function countRequests(page: Page, path: string): () => number {
  const seen: Request[] = [];
  page.on("request", (request) => {
    if (new URL(request.url()).pathname === path) seen.push(request);
  });
  return () => seen.length;
}

for (const status of [502, 504]) {
  test(`pronóstico ${status}: la ficha sigue completa y Reintentar recupera solo el pronóstico (FR-020, FR-021)`, async ({
    page,
  }) => {
    let failing = true;
    await failWhile(page, "**/api/daily-forecast**", status, () => failing);
    const weatherRequests = countRequests(page, "/api/current-weather");
    const forecastRequests = countRequests(page, "/api/daily-forecast");
    await page.goto("/");

    await choose(page, "cordoba", "Córdoba");

    const card = page.getByRole("region", { name: "Córdoba" });
    const section = forecastSection(page);
    await expect(card).toContainText("20,8 °C");
    await expect(card).toContainText("Hora de observación");
    await expect(section.getByRole("alert")).toHaveText(FORECAST_ERROR);
    await expect(section.getByRole("listitem")).toHaveCount(0);
    await expect(page.getByText("Error interno")).toHaveCount(0);
    await expectMobileFriendly(page);

    failing = false;
    await section.getByRole("button", { name: "Reintentar" }).click();

    await expect(section.getByRole("listitem")).toHaveCount(7);
    await expect(section.getByRole("alert")).toHaveCount(0);
    await expect(card).toContainText("20,8 °C");
    expect(forecastRequests()).toBe(2);
    expect(weatherRequests()).toBe(1);
    await expectMobileFriendly(page);
  });
}

test("Reintentar muestra Cargando pronóstico… en lugar del error (FR-018a)", async ({ page }) => {
  let failing = true;
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  await page.route("**/api/daily-forecast**", async (route) => {
    if (failing) {
      return route.fulfill({ status: 502, contentType: "application/json", body: '{"code":"PROVIDER_UNAVAILABLE"}' });
    }
    await released;
    return route.continue();
  });
  await page.goto("/");
  await choose(page, "cordoba", "Córdoba");
  const section = forecastSection(page);
  await expect(section.getByRole("alert")).toHaveText(FORECAST_ERROR);

  failing = false;
  await section.getByRole("button", { name: "Reintentar" }).click();

  await expect(section).toContainText("Cargando pronóstico…");
  await expect(section.getByRole("alert")).toHaveCount(0);
  await expect(section.getByRole("button", { name: "Reintentar" })).toHaveCount(0);
  await expectMobileFriendly(page);
  release();
  await expect(section.getByRole("listitem")).toHaveCount(7);
});

test("clima 502: Error interno en la ficha y el pronóstico debajo (FR-022, FR-022a)", async ({ page }) => {
  await failWhile(page, "**/api/current-weather**", 502, () => true);
  await page.goto("/");

  await choose(page, "cordoba", "Córdoba");

  const card = page.getByRole("region", { name: "Córdoba" });
  await expect(card.getByText("Error interno")).toBeVisible();
  await expect(card).not.toContainText("°C");
  await expect(forecastSection(page).getByRole("listitem")).toHaveCount(7);
  await expect(page.getByText("Error interno")).toHaveCount(1);
  await expect(page.getByText(FORECAST_ERROR)).toHaveCount(0);
  await expectMobileFriendly(page);
});

test("ambos 502: los dos mensajes, y Actualizar recupera los dos", async ({ page }) => {
  let failing = true;
  await failWhile(page, "**/api/current-weather**", 502, () => failing);
  await failWhile(page, "**/api/daily-forecast**", 502, () => failing);
  await page.goto("/");

  await choose(page, "cordoba", "Córdoba");

  const card = page.getByRole("region", { name: "Córdoba" });
  const section = forecastSection(page);
  await expect(card.getByText("Error interno")).toBeVisible();
  await expect(section.getByRole("alert")).toHaveText(FORECAST_ERROR);
  await expect(page.getByText("Error interno")).toHaveCount(1);
  await expectMobileFriendly(page);

  failing = false;
  await card.getByRole("button", { name: "Actualizar" }).click();

  await expect(card).toContainText("20,8 °C");
  await expect(section.getByRole("listitem")).toHaveCount(7);
  await expect(page.getByText("Error interno")).toHaveCount(0);
  await expect(page.getByText(FORECAST_ERROR)).toHaveCount(0);
});

test.describe("ciudades que el backend simulado hace fallar", () => {
  test("Paraná: falla el pronóstico y el clima se ve completo", async ({ page }) => {
    await page.goto("/");
    await choose(page, "parana", "Paraná");

    await expect(page.getByRole("region", { name: "Paraná" })).toContainText("Hora de observación");
    await expect(forecastSection(page).getByRole("alert")).toHaveText(FORECAST_ERROR);
    await expect(page.getByText("Error interno")).toHaveCount(0);
    await expectMobileFriendly(page);
  });

  test("Resistencia: falla el clima y el pronóstico se ve completo", async ({ page }) => {
    await page.goto("/");
    await choose(page, "resistencia", "Resistencia");

    await expect(page.getByRole("region", { name: "Resistencia" }).getByText("Error interno")).toBeVisible();
    await expect(forecastSection(page).getByRole("listitem")).toHaveCount(7);
    await expectMobileFriendly(page);
  });

  test("Formosa: fallan los dos y cada parte muestra su mensaje", async ({ page }) => {
    await page.goto("/");
    await choose(page, "formosa", "Formosa");

    await expect(page.getByRole("region", { name: "Formosa" }).getByText("Error interno")).toBeVisible();
    await expect(forecastSection(page).getByRole("alert")).toHaveText(FORECAST_ERROR);
    await expect(forecastSection(page).getByRole("button", { name: "Reintentar" })).toBeVisible();
    await expectMobileFriendly(page);
  });
});
