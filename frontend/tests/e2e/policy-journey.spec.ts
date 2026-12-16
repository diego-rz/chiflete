import type { Page } from "@playwright/test";
import { expect, test } from "./policy";

/**
 * Recorrido completo de las funcionalidades 001 a 004 con la política de contenido en vigor
 * (005, US4, FR-031, SC-007): búsqueda y "Ver más resultados", ubicación, clima con cada condición,
 * pronóstico y los fallos de cada parte, en tema claro y en oscuro. Las afirmaciones de cada
 * funcionalidad son las de sus propias pruebas; aquí solo importa que todo funcione y que el
 * navegador no informe ningún incumplimiento, y de eso se encarga `./policy` al terminar cada prueba.
 */

const CORDOBA = { latitude: -31.4167, longitude: -64.1833 };

async function choose(page: Page, query: string, name: string): Promise<void> {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByTestId("search-results").getByRole("list").getByRole("button").first().click();
  await expect(page.getByRole("region", { name })).toBeVisible();
  await expect(page.getByText("Cargando…")).toHaveCount(0);
}

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(`tema ${colorScheme}`, () => {
    test.use({ colorScheme });

    test(`búsqueda, resultados adicionales, clima y pronóstico sin incumplimientos de política (005, FR-031, SC-007)`, async ({
      page,
    }) => {
      await page.goto("/");
      await expect(page.getByLabel("Buscar ciudad")).toBeVisible();

      await page.getByLabel("Buscar ciudad").fill("san");
      const results = page.getByRole("list").getByRole("button");
      await expect(results).toHaveCount(5);
      await page.getByRole("button", { name: "Ver más resultados" }).click();
      await expect(results).toHaveCount(10);

      await choose(page, "cordoba", "Córdoba");
      const card = page.getByRole("region", { name: "Córdoba" });
      await expect(card).toContainText("20,8 °C");
      await expect(page.getByRole("region", { name: "Próximos días" }).getByRole("listitem")).toHaveCount(7);

      await card.getByRole("button", { name: "Actualizar" }).click();
      await expect(card).toContainText("20,8 °C");
    });

    test(`ubicación del usuario: ciudad más cercana, clima y pronóstico sin incumplimientos de política (005, FR-031, SC-007)`, async ({
      page,
      context,
    }) => {
      await context.grantPermissions(["geolocation"]);
      await context.setGeolocation(CORDOBA);
      await page.goto("/");

      await page.getByRole("button", { name: "Usar mi ubicación" }).click();

      await expect(page.getByRole("region", { name: "Córdoba" })).toContainText("20,8 °C");
      await expect(page.getByRole("region", { name: "Próximos días" }).getByRole("listitem")).toHaveCount(7);
    });

    test(`cada condición, de día y de noche, y los datos parciales sin incumplimientos de política (005, FR-031, SC-007)`, async ({
      page,
    }) => {
      await page.goto("/");

      for (const [query, name] of [
        ["mendoza", "Mendoza"],
        ["salta", "Salta"],
        ["neuqu", "Neuquén"],
        ["lima", "Lima"],
        ["la plata", "La Plata"],
        ["posadas", "Posadas"],
        ["tokio", "Tokio"],
        ["longyearbyen", "Longyearbyen"],
        ["trelew", "Trelew"],
        ["ushuaia", "Ushuaia"],
        ["vostok", "Vostok"],
      ] as const) {
        await choose(page, query, name);
      }
    });

    test(`el clima y el pronóstico fallan por separado sin incumplimientos de política (005, FR-031, SC-007)`, async ({
      page,
    }) => {
      await page.goto("/");

      for (const [query, name] of [
        ["paran", "Paraná"],
        ["resistencia", "Resistencia"],
        ["formosa", "Formosa"],
      ] as const) {
        await page.getByLabel("Buscar ciudad").fill(query);
        await page.getByTestId("search-results").getByRole("list").getByRole("button").first().click();
        await expect(page.getByRole("region", { name })).toBeVisible();
        await expect(page.getByText("Cargando…")).toHaveCount(0);
      }
    });
  });
}
