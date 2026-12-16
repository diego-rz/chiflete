import type { Page } from "@playwright/test";
import { expect, test } from "./policy";

/** Recorrido con teclado y foco visible (003, FR-024, criterio 4 de US3). */

async function focused(page: Page) {
  return page.evaluate(() => {
    const element = document.activeElement;
    if (!(element instanceof HTMLElement)) throw new Error("Sin foco");
    const style = getComputedStyle(element);
    return {
      label: element.getAttribute("aria-label") ?? element.textContent?.trim() ?? "",
      tag: element.tagName.toLowerCase(),
      outlineStyle: style.outlineStyle,
      outlineWidth: Number.parseFloat(style.outlineWidth),
    };
  });
}

for (const colorScheme of ["light", "dark"] as const) {
  for (const [city, query] of [
    ["Córdoba", "cordoba"],
    ["Mendoza", "mendoza"],
  ] as const) {
    test(`orden lógico y foco visible (${colorScheme}, ${city})`, async ({ page }) => {
      await page.emulateMedia({ colorScheme });
      await page.goto("/");
      // Ciudad cargada (de noche en Córdoba, de día en Mendoza) para recorrer también la escena.
      await page.getByLabel("Buscar ciudad").fill(query);
      await page.getByRole("list").getByRole("button").first().click();
      await expect(page.getByText("Hora de observación")).toBeVisible();
      await page.getByLabel("Buscar ciudad").fill("san");
      await expect(page.getByRole("button", { name: "Ver más resultados" })).toBeVisible();

      // Un clic en la esquina superior fija el punto de partida del tabulador al inicio de la página.
      await page.evaluate(() => {
        if (document.activeElement instanceof HTMLElement) document.activeElement.blur();
      });
      await page.mouse.click(2, 2);
      const order: string[] = [];
      // 004: las 7 filas del pronóstico (botones) van entre "Actualizar" y la atribución.
      for (let i = 0; i < 18; i++) {
        await page.keyboard.press("Tab");
        const current = await focused(page);
        expect(current.outlineStyle, current.label).not.toBe("none");
        expect(current.outlineWidth, current.label).toBeGreaterThanOrEqual(2);
        order.push(current.tag === "input" ? "input" : current.label);
      }

      expect(order[0]).toBe("Usar mi ubicación");
      expect(order[1]).toBe("input");
      // Cinco resultados de "san", luego "Ver más resultados", "Actualizar", los 7 días del
      // pronóstico (004) y la atribución.
      expect(order.indexOf("Ver más resultados")).toBe(7);
      expect(order.indexOf("Actualizar")).toBe(8);
      const days = ["Hoy", "Sáb 5", "Dom 6", "Lun 7", "Mar 8", "Mié 9", "Jue 10"];
      expect(order.slice(9, 16).map((label, i) => label.startsWith(days[i]))).toEqual(days.map(() => true));
      expect(order.slice(16, 18)).toEqual(["Open-Meteo", "GeoNames"]);

      // 004, FR-027: con el pronóstico en error, "Reintentar" va entre "Actualizar" y la atribución.
      await page.route("**/api/daily-forecast**", (route) =>
        route.fulfill({ status: 502, contentType: "application/json", body: '{"code":"PROVIDER_UNAVAILABLE"}' }),
      );
      await page.getByRole("button", { name: "Actualizar" }).click();
      await expect(page.getByRole("button", { name: "Reintentar" })).toBeVisible();
      // El clic en "Actualizar" desplazó la página: se vuelve arriba antes de fijar el punto de partida.
      await page.evaluate(() => {
        if (document.activeElement instanceof HTMLElement) document.activeElement.blur();
        window.scrollTo(0, 0);
      });
      await page.mouse.click(2, 2);
      const withError: string[] = [];
      for (let i = 0; i < 12; i++) {
        await page.keyboard.press("Tab");
        const current = await focused(page);
        expect(current.outlineStyle, current.label).not.toBe("none");
        expect(current.outlineWidth, current.label).toBeGreaterThanOrEqual(2);
        withError.push(current.tag === "input" ? "input" : current.label);
      }
      expect(withError.slice(7)).toEqual(["Ver más resultados", "Actualizar", "Reintentar", "Open-Meteo", "GeoNames"]);
    });
  }
}
