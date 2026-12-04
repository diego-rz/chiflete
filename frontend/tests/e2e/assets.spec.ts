import { expect, test } from "@playwright/test";

/**
 * 003, research R8 y FR-028: la fuente es la local servida por la propia aplicación y el
 * navegador no pide nada a terceros.
 */
test("la fuente es local y ninguna petición sale del origen de la aplicación", async ({ page, baseURL }) => {
  const origin = new URL(baseURL!).origin;
  const requests: string[] = [];
  page.on("request", (request) => requests.push(request.url()));

  await page.goto("/");
  await page.evaluate(() => document.fonts.ready);

  const family = await page.evaluate(() => getComputedStyle(document.body).fontFamily);
  expect(family).not.toMatch(/^system-ui/);
  const loaded = await page.evaluate(() =>
    [...document.fonts].filter((face) => face.status === "loaded").map((face) => face.family),
  );
  expect(loaded.length).toBeGreaterThan(0);
  expect(requests.some((url) => url.startsWith(`${origin}/_next/static/media/`) && url.endsWith(".woff2"))).toBe(true);

  await page.getByLabel("Buscar ciudad").fill("mendoza");
  await page.getByRole("list").getByRole("button").first().click();
  await expect(page.getByRole("region", { name: "Mendoza" })).toContainText("22,4 °C");

  const external = requests.filter((url) => !url.startsWith(origin) && !url.startsWith("data:"));
  expect(external).toEqual([]);
});
