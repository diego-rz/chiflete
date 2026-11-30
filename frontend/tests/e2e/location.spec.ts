import { expect, test, type BrowserContext, type Page } from "@playwright/test";
import { expectMobileFriendly } from "./mobile";

/**
 * Clima en mi ubicación (002). La ubicación la simula Playwright; el backend simulado responde
 * según la ubicación ya redondeada a 2 decimales (tests/e2e/mock-backend.mts).
 */

const CORDOBA = { latitude: -31.4167, longitude: -64.1833 };
/** Se redondea a (-31.43, -64.19), que el backend simulado responde con 1,5 s de demora. */
const CORDOBA_SLOW = { latitude: -31.4333, longitude: -64.1899 };

declare global {
  interface Window {
    geolocationCalls: number;
  }
}

async function shareLocation(context: BrowserContext, location: { latitude: number; longitude: number }) {
  await context.grantPermissions(["geolocation"]);
  await context.setGeolocation(location);
}

function locateButton(page: Page) {
  return page.getByRole("button", { name: "Usar mi ubicación" });
}

test.afterEach(async ({ page }) => {
  await expectMobileFriendly(page);
});

test("al abrir la aplicación no se pide la ubicación (FR-002, SC-006)", async ({ page }) => {
  await page.addInitScript(() => {
    window.geolocationCalls = 0;
    const geolocation = navigator.geolocation;
    const original = geolocation.getCurrentPosition.bind(geolocation);
    geolocation.getCurrentPosition = (...args: Parameters<Geolocation["getCurrentPosition"]>) => {
      window.geolocationCalls += 1;
      original(...args);
    };
  });
  const nearestRequests: string[] = [];
  page.on("request", (request) => {
    if (request.url().includes("/api/nearest-city")) nearestRequests.push(request.url());
  });

  await page.goto("/");
  await expect(locateButton(page)).toBeVisible();

  expect(await page.evaluate(() => window.geolocationCalls)).toBe(0);
  expect(nearestRequests).toEqual([]);
});

test("con una pulsación se ve el clima de la ciudad más cercana y su distancia", async ({ page, context }) => {
  await shareLocation(context, CORDOBA);
  await page.goto("/");

  const nearest = page.waitForRequest((request) => request.url().includes("/api/nearest-city"));
  await locateButton(page).click();
  const request = await nearest;

  // La ubicación viaja en el cuerpo de un POST, nunca en la URL (research R6).
  expect(request.method()).toBe("POST");
  expect(request.url()).not.toMatch(/31\.4|64\.1/);
  expect(request.postDataJSON()).toEqual({ latitude: -31.42, longitude: -64.18 });

  const card = page.getByRole("region", { name: "Córdoba" });
  await expect(card).toContainText("A 2 km de tu ubicación");
  await expect(card).toContainText("Provincia de Córdoba · Argentina");
  await expect(card).toContainText("20,8 °C");
  await expect(card).toContainText("Hora de observación");
  await expectMobileFriendly(page);

  // "Actualizar" refresca la misma ciudad sin volver a detectar la ubicación (FR-010).
  const nearestAgain: string[] = [];
  page.on("request", (r) => {
    if (r.url().includes("/api/nearest-city")) nearestAgain.push(r.url());
  });
  const refreshed = page.waitForRequest((r) => r.url().includes("/api/current-weather"));
  await card.getByRole("button", { name: "Actualizar" }).click();
  await refreshed;
  await expect(card).toContainText("20,8 °C");
  expect(nearestAgain).toEqual([]);

  // Elegir otra ciudad escribiendo quita la distancia.
  await page.getByLabel("Buscar ciudad").fill("rosario");
  await page.getByRole("list").getByRole("button").first().click();
  const rosario = page.getByRole("region", { name: "Rosario" });
  await expect(rosario).toContainText("17,3 °C");
  await expect(page.getByText(/de tu ubicación/)).toHaveCount(0);

  // Nada queda guardado en el navegador (FR-019).
  expect(await context.cookies()).toEqual([]);
  const storage = await page.evaluate(() => ({ local: localStorage.length, session: sessionStorage.length }));
  expect(storage).toEqual({ local: 0, session: 0 });
});

test("si el usuario escribe mientras se detecta la ubicación, el resultado se descarta (FR-006)", async ({
  page,
  context,
}) => {
  await shareLocation(context, CORDOBA_SLOW);
  await page.goto("/");

  const nearest = page.waitForResponse((response) => response.url().includes("/api/nearest-city"));
  await locateButton(page).click();
  await page.getByLabel("Buscar ciudad").fill("ros");
  await nearest;

  await expect(page.getByRole("list").getByRole("button").first()).toContainText("Rosario");
  // Margen para que una actualización tardía, si la hubiera, llegue a la pantalla.
  await page.waitForTimeout(300);
  await expect(page.getByRole("region", { name: "Córdoba" })).toHaveCount(0);
  await expect(page.getByText(/de tu ubicación/)).toHaveCount(0);
});

test("una ciudad lejana se muestra con su distancia (US3, escenario 1)", async ({ page, context }) => {
  await shareLocation(context, { latitude: -32.95, longitude: -61.85 });
  await page.goto("/");

  await locateButton(page).click();

  const card = page.getByRole("region", { name: "Rosario" });
  await expect(card).toContainText("A 120 km de tu ubicación");
  await expect(card).toContainText("17,3 °C");
});

test("sin ninguna ciudad a 300 km o menos se informa y no se muestra clima (FR-011b)", async ({ page, context }) => {
  await shareLocation(context, { latitude: -45, longitude: -50 });
  await page.goto("/");

  await locateButton(page).click();

  await expect(
    page.getByText("No encontramos ninguna ciudad cerca de tu ubicación. Puedes buscarla escribiendo."),
  ).toBeVisible();
  await expect(page.getByRole("region")).toHaveCount(0);
  await expect(page.getByText("Error interno")).toHaveCount(0);
});

test("si el proveedor falla se muestra Error interno y se puede reintentar (FR-014, FR-016)", async ({
  page,
  context,
}) => {
  await shareLocation(context, { latitude: 0, longitude: 0 });
  await page.goto("/");

  await locateButton(page).click();
  await expect(page.getByText("Error interno")).toBeVisible();
  await expect(page.getByRole("region")).toHaveCount(0);

  await context.setGeolocation(CORDOBA);
  await locateButton(page).click();
  await expect(page.getByRole("region", { name: "Córdoba" })).toContainText("A 2 km de tu ubicación");
  await expect(page.getByText("Error interno")).toHaveCount(0);
});
