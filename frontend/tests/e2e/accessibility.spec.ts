import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

/**
 * Auditoría automática A/AA en todos los estados y en ambos temas (003, SC-004, research R10).
 * axe no evalúa el contraste sobre degradados (lo deja como "incomplete"); eso lo cubre
 * weather-presentation.test.ts sobre los valores de la paleta.
 */

const TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function expectNoViolations(page: Page, state: string) {
  const results = await new AxeBuilder({ page }).withTags(TAGS).analyze();
  const summary = results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`);
  expect(summary, state).toEqual([]);
}

async function choose(page: Page, query: string) {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByTestId("search-results").getByRole("list").getByRole("button").first().click();
  await expect(page.getByText("Hora de observación")).toBeVisible();
  // El fundido de la escena (400 ms) no debe cambiar el resultado de la auditoría.
  await page.waitForTimeout(500);
}

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(`tema ${colorScheme}`, () => {
    test.use({ colorScheme });

    test("búsqueda, ubicación y errores", async ({ page }) => {
      await page.addInitScript(() => {
        const fake: Pick<Geolocation, "getCurrentPosition"> = {
          getCurrentPosition: (_success, failure) =>
            failure?.({ code: 1, message: "", PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }),
        };
        Object.defineProperty(navigator, "geolocation", { value: fake, configurable: true });
      });
      await page.goto("/");
      await expectNoViolations(page, "inicial");

      const search = page.getByLabel("Buscar ciudad");
      let release!: () => void;
      const released = new Promise<void>((resolve) => (release = resolve));
      await page.route("**/api/cities**", async (route) => {
        await released;
        await route.continue();
      });
      await search.fill("cor");
      await expect(page.getByText("Buscando…")).toBeVisible();
      await expectNoViolations(page, "buscando");
      release();
      await expect(page.getByRole("list")).toBeVisible();
      await expectNoViolations(page, "resultados");
      await page.unroute("**/api/cities**");

      await search.fill("xyzqwv");
      await expect(page.getByText("Sin resultados")).toBeVisible();
      await expectNoViolations(page, "sin resultados");

      await search.fill("errores");
      await expect(page.getByText("Error interno")).toBeVisible();
      await expectNoViolations(page, "error de búsqueda");

      await page.getByRole("button", { name: "Usar mi ubicación" }).click();
      await expect(page.getByText(/no diste permiso/)).toBeVisible();
      await expectNoViolations(page, "permiso denegado");
    });

    test("clima: carga, condiciones, sin condición, desactualizado y error", async ({ page }) => {
      await page.goto("/");

      let release!: () => void;
      const released = new Promise<void>((resolve) => (release = resolve));
      await page.route("**/api/current-weather**", async (route) => {
        await released;
        await route.continue();
      });
      await page.getByLabel("Buscar ciudad").fill("mendoza");
      await page.getByRole("list").getByRole("button").first().click();
      await expect(page.getByText("Cargando…")).toBeVisible();
      await expectNoViolations(page, "cargando clima");
      release();
      await expect(page.getByText("Hora de observación")).toBeVisible();
      await page.unroute("**/api/current-weather**");
      await page.waitForTimeout(500);
      await expectNoViolations(page, "Mendoza");

      for (const city of ["cordoba", "posadas", "lima", "ushuaia", "vostok"]) {
        await choose(page, city);
        await expectNoViolations(page, city);
      }

      await page.route("**/api/current-weather**", (route) =>
        route.fulfill({ status: 502, contentType: "application/json", body: '{"code":"PROVIDER_UNAVAILABLE"}' }),
      );
      await page.getByRole("button", { name: "Actualizar" }).click();
      await expect(page.getByText("Error interno")).toBeVisible();
      await expectNoViolations(page, "error de clima");
    });
  });
}
