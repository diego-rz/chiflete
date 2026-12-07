import { expect, test, type Page } from "@playwright/test";
import { expectMobileFriendly } from "./mobile";

/**
 * Pronóstico de los próximos días (004). Backend simulado (tests/e2e/mock-backend.mts) a 320 px.
 */

async function choose(page: Page, query: string, name: string) {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByRole("button", { name: new RegExp(`^${name}`) }).first().click();
}

function forecastSection(page: Page) {
  return page.getByRole("region", { name: "Próximos días" });
}

test.describe("US1: lista de los próximos días", () => {
  test("Córdoba: 7 filas debajo de la ficha, empezando por Hoy", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");

    const card = page.getByRole("region", { name: "Córdoba" });
    const section = forecastSection(page);
    const rows = section.getByRole("listitem");
    await expect(rows).toHaveCount(7);
    await expect(card).toContainText("20,8 °C");

    const cardBox = await card.boundingBox();
    const sectionBox = await section.boundingBox();
    expect(sectionBox!.y).toBeGreaterThanOrEqual(cardBox!.y + cardBox!.height);

    await expect(rows.nth(0)).toContainText("Hoy");
    await expect(rows.nth(1)).toContainText("Sáb 5");
    await expect(rows.nth(2)).toContainText("Dom 6");
    await expect(rows.nth(6)).toContainText("Jue 10");
    await expect(rows.nth(0)).toContainText("24,3 °C");
    await expect(rows.nth(0)).toContainText("14,8 °C");
    await expect(rows.nth(0)).toContainText("0 %");
    await expect(rows.nth(0).getByRole("img", { name: "Nubes que cubren el sol" })).toBeVisible();
    await expect(rows.nth(5).getByRole("img", { name: "Nube con un rayo de día" })).toBeVisible();
    await expectMobileFriendly(page);
  });

  test("por ubicación se ve el mismo pronóstico (FR-016)", async ({ page, context }) => {
    await context.grantPermissions(["geolocation"]);
    await context.setGeolocation({ latitude: -31.4167, longitude: -64.1833 });
    await page.goto("/");

    await page.getByRole("button", { name: "Usar mi ubicación" }).click();

    const rows = forecastSection(page).getByRole("listitem");
    await expect(rows).toHaveCount(7);
    await expect(rows.nth(0)).toContainText("Hoy");
    await expect(rows.nth(0)).toContainText("24,3 °C");
    await expect(rows.nth(1)).toContainText("Sáb 5");
    await expectMobileFriendly(page);
  });

  test("Trelew: datos ausentes como - e icono neutro, y 0 % como cero (FR-014, FR-015)", async ({ page }) => {
    await page.goto("/");
    await choose(page, "trelew", "Trelew");

    const rows = forecastSection(page).getByRole("listitem");
    await expect(rows).toHaveCount(7);
    await expect(rows.nth(0)).toContainText("0 %");
    await expect(rows.nth(1).getByRole("img", { name: "Condición no informada" })).toBeVisible();
    await expect(rows.nth(1)).toContainText("Mínima -");
    await expectMobileFriendly(page);
  });

  test("Longyearbyen: temperaturas bajo cero caben a 320 px", async ({ page }) => {
    await page.goto("/");
    await choose(page, "longyearbyen", "Longyearbyen");

    const rows = forecastSection(page).getByRole("listitem");
    await expect(rows).toHaveCount(7);
    await expect(rows.nth(6)).toContainText("-10,2 °C");
    await expectMobileFriendly(page);
  });

  test("al cambiar de ciudad no queda ninguna fila de la anterior (FR-017)", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    const section = forecastSection(page);
    await expect(section.getByRole("listitem")).toHaveCount(7);

    let release!: () => void;
    const released = new Promise<void>((resolve) => (release = resolve));
    await page.route("**/api/daily-forecast**", async (route) => {
      await released;
      await route.continue();
    });
    await choose(page, "tokio", "Tokio");

    await expect(section).toContainText("Cargando pronóstico…");
    await expect(section.getByRole("listitem")).toHaveCount(0);
    await expect(page.getByText("24,3 °C")).toHaveCount(0);
    await expectMobileFriendly(page);
    release();
    await expect(section.getByRole("listitem")).toHaveCount(7);
    await expect(section.getByRole("listitem").nth(0)).toContainText("16,3 °C");
    await expect(page.getByText("24,3 °C")).toHaveCount(0);
  });

  test("Actualizar muestra Cargando pronóstico… sin filas y luego las 7 (FR-018, FR-018a)", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    const section = forecastSection(page);
    await expect(section.getByRole("listitem")).toHaveCount(7);

    let release!: () => void;
    const released = new Promise<void>((resolve) => (release = resolve));
    await page.route("**/api/daily-forecast**", async (route) => {
      await released;
      await route.continue();
    });
    const refreshed = page.waitForRequest((request) => request.url().includes("/api/daily-forecast"));
    await page.getByRole("region", { name: "Córdoba" }).getByRole("button", { name: "Actualizar" }).click();
    await refreshed;

    await expect(section).toContainText("Cargando pronóstico…");
    await expect(section.getByRole("listitem")).toHaveCount(0);
    await expectMobileFriendly(page);
    release();
    await expect(section.getByRole("listitem")).toHaveCount(7);
    await expect(section.getByRole("listitem").nth(0)).toContainText("Hoy");
  });
});

for (const timezoneId of ["America/Argentina/Buenos_Aires", "Pacific/Honolulu"]) {
  test.describe(`US1: Tokio con el dispositivo en ${timezoneId} (SC-010)`, () => {
    test.use({ timezoneId });

    test("Hoy es la fecha local de Tokio", async ({ page }) => {
      await page.goto("/");
      await choose(page, "tokio", "Tokio");

      const rows = forecastSection(page).getByRole("listitem");
      await expect(rows).toHaveCount(7);
      await expect(rows.nth(0)).toContainText("Hoy");
      await expect(rows.nth(0)).toContainText("16,3 °C");
      await expect(rows.nth(1)).toContainText("Dom 6");
      await expect(rows.nth(6)).toContainText("Vie 11");
      await expectMobileFriendly(page);
    });
  });
}
