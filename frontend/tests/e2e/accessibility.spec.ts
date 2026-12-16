import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { expect, test } from "./policy";
import { type UvLevel, uvBadgeColors } from "../../src/lib/weather-presentation";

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

    test("pronóstico: cargando, plegado, las 5 etiquetas UV desplegadas y error (004, SC-006)", async ({ page }) => {
      await page.goto("/");

      let release!: () => void;
      const released = new Promise<void>((resolve) => (release = resolve));
      await page.route("**/api/daily-forecast**", async (route) => {
        await released;
        await route.continue();
      });
      // Mendoza recibe el pronóstico por defecto del simulador: UV 11, 8, 6, 3 y 2 en los 5 primeros días.
      await choose(page, "mendoza");
      const section = page.getByRole("region", { name: "Próximos días" });
      await expect(section).toContainText("Cargando pronóstico…");
      await expectNoViolations(page, "cargando pronóstico");
      release();
      const rows = section.getByRole("listitem");
      await expect(rows).toHaveCount(7);
      await page.unroute("**/api/daily-forecast**");
      await expectNoViolations(page, "pronóstico plegado");

      const levels: [UvLevel, string, string][] = [
        ["EXTREME", "11", "Extremo"],
        ["VERY_HIGH", "8", "Muy alto"],
        ["HIGH", "6", "Alto"],
        ["MODERATE", "3", "Moderado"],
        ["LOW", "2", "Bajo"],
      ];
      for (const [index, [level, value, name]] of levels.entries()) {
        await rows.nth(index).getByRole("button").click();
        const badge = rows.nth(index).getByTestId("uv-badge");
        await expect(badge).toHaveAttribute("data-level", level);
        await expect(badge).toContainText(`${value} ${name}`);
        // M3 (fase 4): el color de la OMS también en el navegador, no solo en la prueba unitaria.
        await expect(badge).toHaveCSS("background-color", rgb(uvBadgeColors[level].fill));
        await expect(badge).toHaveCSS("color", rgb(uvBadgeColors[level].text));
      }
      // Incluye el <dl> cuyo término "Índice UV" lleva aria-hidden (research R5, plan "Pendiente de verificar").
      await expectNoViolations(page, "5 etiquetas UV desplegadas");

      await page.route("**/api/daily-forecast**", (route) =>
        route.fulfill({ status: 502, contentType: "application/json", body: '{"code":"PROVIDER_UNAVAILABLE"}' }),
      );
      await page.getByRole("button", { name: "Actualizar" }).click();
      await expect(section.getByRole("button", { name: "Reintentar" })).toBeVisible();
      await expectNoViolations(page, "error del pronóstico");
    });
  });
}

/** `#rrggbb` → `rgb(r, g, b)`, como lo devuelve getComputedStyle. */
function rgb(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => Number.parseInt(hex.slice(i, i + 2), 16));
  return `rgb(${r}, ${g}, ${b})`;
}
