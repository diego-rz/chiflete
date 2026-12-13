import type { Locator, Page } from "@playwright/test";
import { expect, test } from "./policy";
import { expectMobileFriendly } from "./mobile";

/**
 * Presentación de la condición (003, US1). El backend simulado asocia una condición a cada
 * ciudad (tests/e2e/mock-backend.mts).
 */

async function choose(page: Page, query: string, name: string): Promise<Locator> {
  await page.getByLabel("Buscar ciudad").fill(query);
  await page.getByTestId("search-results").getByRole("list").getByRole("button").first().click();
  const region = page.getByRole("region", { name });
  await expect(region.getByText("Hora de observación")).toBeVisible();
  return region;
}

function scene(page: Page): Locator {
  return page.locator("[data-condition]");
}

test.describe("US1: entender el tiempo de un vistazo", () => {
  test("cada ciudad muestra su condición y su variante de día o de noche", async ({ page }) => {
    await page.goto("/");

    const mendoza = await choose(page, "mendoza", "Mendoza");
    await expect(scene(page)).toHaveAttribute("data-condition", "CLEAR");
    await expect(scene(page)).toHaveAttribute("data-daylight", "day");
    await expect(mendoza.getByText("Despejado")).toBeVisible();
    await expect(mendoza.getByText("De día")).toBeVisible();
    // FR-006: el nombre de la condición va antes que la temperatura.
    const order = await mendoza.evaluate((region) => {
      const text = region.textContent ?? "";
      return text.indexOf("Despejado") < text.indexOf("22,4 °C");
    });
    expect(order).toBe(true);
    await expectMobileFriendly(page);

    await choose(page, "cordoba", "Córdoba");
    await expect(scene(page)).toHaveAttribute("data-condition", "CLEAR");
    await expect(scene(page)).toHaveAttribute("data-daylight", "night");
    await expectMobileFriendly(page);

    const salta = await choose(page, "salta", "Salta");
    await expect(scene(page)).toHaveAttribute("data-condition", "PARTLY_CLOUDY");
    await expect(scene(page)).toHaveAttribute("data-daylight", "day");
    await expect(salta.getByText("Parcialmente nublado")).toBeVisible();

    const ushuaia = await choose(page, "ushuaia", "Ushuaia");
    await expect(scene(page)).toHaveAttribute("data-condition", "none");
    await expect(ushuaia.getByTestId("condition-name")).toHaveText("-");

    const vostok = await choose(page, "vostok", "Vostok");
    await expect(scene(page)).toHaveAttribute("data-stale", "true");
    await expect(vostok.getByText("Datos desactualizados")).toBeVisible();
    await expectMobileFriendly(page);
  });

  test("al cambiar de ciudad la carga es neutral y nunca muestra la condición anterior", async ({ page }) => {
    await page.goto("/");
    await choose(page, "cordoba", "Córdoba");
    await expect(scene(page)).toHaveAttribute("data-condition", "CLEAR");

    let release!: () => void;
    const released = new Promise<void>((resolve) => (release = resolve));
    await page.route("**/api/current-weather**", async (route) => {
      await released;
      await route.continue();
    });
    await page.getByLabel("Buscar ciudad").fill("rosario");
    await page.getByTestId("search-results").getByRole("list").getByRole("button").first().click();
    await expect(page.getByRole("region", { name: "Rosario" })).toContainText("Cargando…");
    await expect(scene(page)).toHaveAttribute("data-condition", "none");
    // 004: el pronóstico también nombra condiciones; se acota a la ficha del clima actual.
    await expect(page.getByRole("region", { name: "Rosario" }).getByText("Despejado")).toHaveCount(0);
    await expectMobileFriendly(page);

    release();
    await expect(scene(page)).toHaveAttribute("data-condition", "RAIN");
    await expect(scene(page)).toHaveAttribute("data-daylight", "night");
  });

  test("Actualizar refleja la condición nueva", async ({ page }) => {
    await page.goto("/");
    const cordoba = await choose(page, "cordoba", "Córdoba");
    await expect(scene(page)).toHaveAttribute("data-condition", "CLEAR");

    await page.route("**/api/current-weather**", async (route) => {
      const response = await route.fetch();
      const body = (await response.json()) as Record<string, unknown>;
      await route.fulfill({ response, json: { ...body, condition: "RAIN" } });
    });
    await cordoba.getByRole("button", { name: "Actualizar" }).click();
    await expect(scene(page)).toHaveAttribute("data-condition", "RAIN");
    await expect(cordoba.getByText("Lluvia")).toBeVisible();
  });

  test("el clima por ubicación tiene la misma presentación", async ({ page, context }) => {
    await context.grantPermissions(["geolocation"]);
    await context.setGeolocation({ latitude: -31.4167, longitude: -64.1833 });
    await page.goto("/");
    await page.getByRole("button", { name: "Usar mi ubicación" }).click();

    const cordoba = page.getByRole("region", { name: "Córdoba" });
    await expect(cordoba.getByText("Despejado")).toBeVisible();
    await expect(scene(page)).toHaveAttribute("data-condition", "CLEAR");
    await expect(scene(page)).toHaveAttribute("data-daylight", "night");
    await expectMobileFriendly(page);
  });

  test("un nombre largo no tapa la ilustración ni provoca scroll horizontal", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Buscar ciudad").fill("llanfair");
    await page.getByRole("list").getByRole("button").first().click();
    // 004: "Próximos días" también es un h2; se acota al nombre de la ciudad.
    const heading = page.getByRole("heading", { level: 2, name: /^Llanfair/ });
    await expect(heading).toBeVisible();

    const title = (await heading.boundingBox())!;
    const art = (await page.locator("[data-illustration]").boundingBox())!;
    const overlap =
      title.x < art.x + art.width && art.x < title.x + title.width && title.y < art.y + art.height && art.y < title.y + title.height;
    expect(overlap).toBe(false);
    await expectMobileFriendly(page);
  });
});

test.describe("movimiento (FR-013, FR-023)", () => {
  test("las ilustraciones se animan y el relámpago aparece como mucho cada 6 s", async ({ page }) => {
    await page.goto("/");
    await choose(page, "posadas", "Posadas");
    await expect(scene(page)).toHaveAttribute("data-condition", "THUNDERSTORM");

    const names = await page
      .locator("[data-animated]")
      .evaluateAll((elements) => elements.map((element) => getComputedStyle(element).animationName));
    expect(names.some((name) => name !== "none")).toBe(true);

    const lightning = await page
      .locator('[data-animated="lightning"]')
      .evaluate((element) => Number.parseFloat(getComputedStyle(element).animationDuration));
    expect(lightning).toBeGreaterThanOrEqual(6);
  });

  test("con movimiento reducido nada se anima en la escena", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/");
    await choose(page, "posadas", "Posadas");

    const names = await page
      .locator("[data-animated]")
      .evaluateAll((elements) => elements.map((element) => getComputedStyle(element).animationName));
    expect(names.length).toBeGreaterThan(0);
    expect(names.every((name) => name === "none")).toBe(true);

    const sceneMotion = await scene(page).evaluate((element) => {
      const all = [element, ...element.querySelectorAll("*")];
      return all.map((e) => [getComputedStyle(e).animationName, getComputedStyle(e).transitionDuration]);
    });
    expect(sceneMotion.every(([animation, transition]) => animation === "none" && transition === "0s")).toBe(true);
  });
});

test.describe("movimiento fuera de la escena (FR-023, US3)", () => {
  test("con movimiento reducido nada de la interfaz se anima ni hace transiciones", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/");

    async function expectStill(state: string) {
      const moving = await page.evaluate(() =>
        [...document.querySelectorAll("*")]
          .filter((e) => {
            const style = getComputedStyle(e);
            return style.animationName !== "none" || style.transitionDuration.split(",").some((d) => d.trim() !== "0s");
          })
          .map((e) => e.outerHTML.slice(0, 80)),
      );
      expect(moving, state).toEqual([]);
    }

    let releaseCities!: () => void;
    const citiesReleased = new Promise<void>((resolve) => (releaseCities = resolve));
    await page.route("**/api/cities**", async (route) => {
      await citiesReleased;
      await route.continue();
    });
    await page.getByLabel("Buscar ciudad").fill("cor");
    await expect(page.getByText("Buscando…")).toBeVisible();
    await expectStill("buscando");
    releaseCities();
    await expect(page.getByRole("list")).toBeVisible();
    await expectStill("resultados");

    let releaseWeather!: () => void;
    const weatherReleased = new Promise<void>((resolve) => (releaseWeather = resolve));
    await page.route("**/api/current-weather**", async (route) => {
      await weatherReleased;
      await route.continue();
    });
    await page.getByRole("list").getByRole("button").first().click();
    await expect(page.getByText("Cargando…")).toBeVisible();
    await expectStill("cargando clima");
    releaseWeather();
    await expect(page.getByText("Hora de observación")).toBeVisible();
    await expectStill("clima");
  });
});

