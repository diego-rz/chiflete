import type { Page } from "@playwright/test";
import { expect, test } from "./policy";
import { expectMobileFriendly } from "./mobile";

/**
 * Sin ubicación (002, US2). Los errores se provocan sustituyendo navigator.geolocation, para no
 * depender de cómo cada navegador headless resuelve un permiso no concedido (research R12).
 */

async function failGeolocationWith(page: Page, code: 1 | 2 | 3) {
  await page.addInitScript((errorCode) => {
    const fake: Pick<Geolocation, "getCurrentPosition"> = {
      getCurrentPosition: (_success, failure) =>
        failure?.({ code: errorCode, message: "", PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }),
    };
    Object.defineProperty(navigator, "geolocation", { value: fake, configurable: true });
  }, code);
}

function locateButton(page: Page) {
  return page.getByRole("button", { name: "Usar mi ubicación" });
}

const DENIED = "No pudimos usar tu ubicación porque no diste permiso. Puedes buscar la ciudad escribiendo.";
const UNAVAILABLE = "No pudimos obtener tu ubicación. Puedes buscar la ciudad escribiendo.";

test.afterEach(async ({ page }) => {
  await expectMobileFriendly(page);
});

test("permiso denegado: mensaje, sin clima, y lo mismo al volver a pulsar (FR-012)", async ({ page }) => {
  await failGeolocationWith(page, 1);
  await page.goto("/");

  await locateButton(page).click();
  await expect(page.getByText(DENIED)).toBeVisible();
  await expect(page.getByRole("region")).toHaveCount(0);

  await locateButton(page).click();
  await expect(page.getByText(DENIED)).toHaveCount(1);
  await expect(page.getByText("Error interno")).toHaveCount(0);
});

for (const code of [2, 3] as const) {
  test(`código ${code}: ubicación no disponible, y escribir borra el mensaje y busca (FR-013, FR-017)`, async ({
    page,
  }) => {
    await failGeolocationWith(page, code);
    await page.goto("/");

    await locateButton(page).click();
    await expect(page.getByText(UNAVAILABLE)).toBeVisible();
    await expect(page.getByRole("region")).toHaveCount(0);

    await page.getByLabel("Buscar ciudad").fill("cordoba");
    await expect(page.getByText(UNAVAILABLE)).toHaveCount(0);
    await expect(page.getByRole("list").getByRole("button")).toHaveCount(5);
  });
}

test("sin detección de ubicación el botón no aparece y la búsqueda funciona (FR-003)", async ({ page }) => {
  await page.addInitScript(() => {
    // En Chromium la propiedad vive en el prototipo: sin ella, "geolocation" in navigator es falso.
    Reflect.deleteProperty(Navigator.prototype, "geolocation");
  });
  await page.goto("/");

  await expect(page.getByLabel("Buscar ciudad")).toBeVisible();
  await expect(locateButton(page)).toHaveCount(0);
  await page.getByLabel("Buscar ciudad").fill("cordoba");
  await expect(page.getByRole("list").getByRole("button")).toHaveCount(5);
});
