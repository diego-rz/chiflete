import type { Page } from "@playwright/test";
import { expect, test } from "./policy";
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

/** Botón de la fila `index` (todo el resumen del día) y su detalle. */
function day(page: Page, index: number) {
  const item = forecastSection(page).getByRole("listitem").nth(index);
  return { item, button: item.getByRole("button") };
}

test.describe("US2: detalle de un día", () => {
  test("Córdoba: Hoy se despliega con viento, UV y amanecer/atardecer, y se pliega", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    const today = day(page, 0);
    await expect(today.button).toHaveAttribute("aria-expanded", "false");
    const detail = page.locator(`#${await today.button.getAttribute("aria-controls")}`);
    await expect(detail).toBeHidden();
    await expect(today.item.getByText("Viento máximo")).toBeHidden();

    await today.button.click();

    await expect(today.button).toHaveAttribute("aria-expanded", "true");
    await expect(detail).toBeVisible();
    await expect(detail).toContainText("Viento máximo");
    await expect(detail).toContainText("16,6 km/h");
    await expect(detail).toContainText("NE");
    const badge = detail.getByTestId("uv-badge");
    await expect(badge).toContainText("9");
    await expect(badge).toContainText("Muy alto");
    await expect(badge).toHaveCSS("background-color", "rgb(222, 0, 41)");
    await expect(detail).toContainText("Amanecer");
    await expect(detail).toContainText("06:04");
    await expect(detail).toContainText("Atardecer");
    await expect(detail).toContainText("20:09");
    await expect(detail).toContainText("hora local de la ciudad");
    await expectMobileFriendly(page);

    await today.button.click();
    await expect(today.button).toHaveAttribute("aria-expanded", "false");
    await expect(detail).toBeHidden();
  });

  test("desplegar otra fila no pliega la primera, y a 320 px caben varias abiertas", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");

    for (const index of [0, 1, 5]) await day(page, index).button.click();

    for (const index of [0, 1, 5]) await expect(day(page, index).button).toHaveAttribute("aria-expanded", "true");
    await expect(day(page, 2).button).toHaveAttribute("aria-expanded", "false");
    await expectMobileFriendly(page);
  });

  test("con teclado: Tab hasta la fila, Enter y Espacio despliegan y pliegan, con foco visible", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    const { button } = day(page, 0);
    await expect(button).toBeVisible();

    // Desde el botón Actualizar de la ficha, el siguiente elemento enfocable es la primera fila.
    await page.getByRole("region", { name: "Córdoba" }).getByRole("button", { name: "Actualizar" }).focus();
    await page.keyboard.press("Tab");
    await expect(button).toBeFocused();
    const outline = await button.evaluate((element) => getComputedStyle(element).outlineStyle);
    expect(outline).not.toBe("none");

    await page.keyboard.press("Enter");
    await expect(button).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press("Enter");
    await expect(button).toHaveAttribute("aria-expanded", "false");
    await page.keyboard.press("Space");
    await expect(button).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press("Space");
    await expect(button).toHaveAttribute("aria-expanded", "false");
  });

  test("Longyearbyen: amanecer y atardecer -, UV 0 Bajo", async ({ page }) => {
    await page.goto("/");
    await choose(page, "longyearbyen", "Longyearbyen");
    const today = day(page, 0);

    await today.button.click();

    const detail = page.locator(`#${await today.button.getAttribute("aria-controls")}`);
    await expect(detail).toContainText("Amanecer -");
    await expect(detail).toContainText("Atardecer -");
    await expect(detail).not.toContainText("hora local de la ciudad");
    await expect(detail.getByTestId("uv-badge")).toContainText("0");
    await expect(detail.getByTestId("uv-badge")).toContainText("Bajo");
    await expectMobileFriendly(page);
  });

  test("tras Actualizar todas las filas vuelven plegadas (FR-018a)", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    for (const index of [0, 3]) await day(page, index).button.click();
    await expect(day(page, 3).button).toHaveAttribute("aria-expanded", "true");

    const refreshed = page.waitForResponse((response) => response.url().includes("/api/daily-forecast"));
    await page.getByRole("region", { name: "Córdoba" }).getByRole("button", { name: "Actualizar" }).click();
    await refreshed;

    const rows = forecastSection(page).getByRole("listitem");
    await expect(rows).toHaveCount(7);
    for (let index = 0; index < 7; index++) {
      await expect(day(page, index).button).toHaveAttribute("aria-expanded", "false");
    }
  });

  test("con movimiento reducido el detalle aparece sin animación ni transición (FR-029)", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    const today = day(page, 0);

    await today.button.click();

    const detail = page.locator(`#${await today.button.getAttribute("aria-controls")}`);
    await expect(detail).toBeVisible();
    for (const element of [detail, today.button]) {
      const timing = await element.evaluate((e) => {
        const style = getComputedStyle(e);
        return { transition: style.transitionDuration, animation: style.animationName };
      });
      expect(timing).toEqual({ transition: "0s", animation: "none" });
    }
  });
});

test.describe("US2: Tokio con el dispositivo en Pacific/Honolulu (SC-010)", () => {
  test.use({ timezoneId: "Pacific/Honolulu" });

  test("el amanecer es la hora local de la ciudad, no la del dispositivo", async ({ page }) => {
    await page.goto("/");
    await choose(page, "tokio", "Tokio");
    const today = day(page, 0);

    await today.button.click();

    const detail = page.locator(`#${await today.button.getAttribute("aria-controls")}`);
    await expect(detail).toContainText("Amanecer 06:35");
    await expect(detail).toContainText("Atardecer 16:27");
    await expect(detail).toContainText("hora local de la ciudad");
  });
});
