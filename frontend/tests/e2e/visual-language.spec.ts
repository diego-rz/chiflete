import type { Page } from "@playwright/test";
import { expect, test } from "./policy";
import { themeTokens } from "../../src/lib/weather-presentation";
import { expectMobileFriendly } from "./mobile";

/** Lenguaje visual común y temas (003, US2). */

function rgb(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => Number.parseInt(hex.slice(i, i + 2), 16));
  return `rgb(${r}, ${g}, ${b})`;
}

async function bodyBackground(page: Page): Promise<string> {
  return page.evaluate(() => getComputedStyle(document.body).backgroundColor);
}

async function denyGeolocation(page: Page) {
  await page.addInitScript(() => {
    const fake: Pick<Geolocation, "getCurrentPosition"> = {
      getCurrentPosition: (_success, failure) =>
        failure?.({ code: 1, message: "", PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }),
    };
    Object.defineProperty(navigator, "geolocation", { value: fake, configurable: true });
  });
}

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(`tema ${colorScheme}`, () => {
    test.use({ colorScheme });

    test("pantalla inicial neutral con la búsqueda y la ubicación a la vista", async ({ page }) => {
      await page.goto("/");

      expect(await bodyBackground(page)).toBe(rgb(themeTokens[colorScheme].background));
      await expect(page.locator("[data-condition]")).toHaveAttribute("data-condition", "none");
      await expect(page.getByTestId("condition-name")).toHaveCount(0);
      await expect(page.getByLabel("Buscar ciudad")).toBeVisible();
      await expect(page.getByRole("button", { name: "Usar mi ubicación" })).toBeVisible();
      await expectMobileFriendly(page);
    });

    test("carga, vacío, error y aviso se distinguen por icono y texto", async ({ page }) => {
      await denyGeolocation(page);
      await page.goto("/");
      const search = page.getByLabel("Buscar ciudad");

      let release!: () => void;
      const released = new Promise<void>((resolve) => (release = resolve));
      await page.route("**/api/cities**", async (route) => {
        await released;
        await route.continue();
      });
      await search.fill("xyzqwv");
      const loading = page.getByTestId("search-results").getByRole("status");
      await expect(loading).toContainText("Buscando…");
      await expect(loading.locator('svg[aria-hidden="true"]')).toHaveCount(1);
      await expectMobileFriendly(page);
      release();

      const empty = page.locator('[data-state="empty"]');
      await expect(empty).toContainText("Sin resultados");
      await expect(empty.locator('svg[aria-hidden="true"]')).toHaveCount(1);
      await expectMobileFriendly(page);
      await page.unroute("**/api/cities**");

      await search.fill("errores");
      const error = page.getByRole("alert").filter({ hasText: "Error interno" });
      await expect(error).toHaveText("Error interno");
      await expect(error.locator('svg[aria-hidden="true"]')).toHaveCount(1);
      await expectMobileFriendly(page);

      await page.getByRole("button", { name: "Usar mi ubicación" }).click();
      const warning = page.getByRole("status").filter({ hasText: "no diste permiso" });
      await expect(warning).toBeVisible();
      await expect(warning.locator('svg[aria-hidden="true"]')).toHaveCount(1);
      await expectMobileFriendly(page);
    });
  });
}

test("el tema cambia sin recargar y no altera una escena con condición", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "light" });
  await page.goto("/");
  expect(await bodyBackground(page)).toBe(rgb(themeTokens.light.background));

  await page.getByLabel("Buscar ciudad").fill("mendoza");
  await page.getByRole("list").getByRole("button").first().click();
  const scene = page.locator("[data-condition]");
  await expect(scene).toHaveAttribute("data-condition", "CLEAR");
  const before = await scene.getAttribute("style");

  await page.emulateMedia({ colorScheme: "dark" });
  expect(await bodyBackground(page)).toBe(rgb(themeTokens.dark.background));
  expect(await scene.getAttribute("style")).toBe(before);
  await expectMobileFriendly(page);
});
