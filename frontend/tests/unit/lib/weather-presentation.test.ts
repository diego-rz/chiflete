import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import {
  dim,
  neutralThemes,
  palettes,
  type ScenePalette,
  themeTokens,
  type UvLevel,
  uvBadgeColors,
  uvLevelOf,
  uvReferenceColors,
  variantOf,
} from "@/lib/weather-presentation";
import { contrastRatio, oklchHue, relativeLuminance } from "./contrast";

const THEMES = ["light", "dark"] as const;
const CSS = readFileSync("src/app/globals.css", "utf8");

/** Variables `--nombre: #valor;` de un bloque CSS. */
function variables(block: string): Record<string, string> {
  return Object.fromEntries([...block.matchAll(/--([a-z-]+):\s*(#[0-9a-f]{6})\s*;/gi)].map((m) => [m[1], m[2].toLowerCase()]));
}

/** Contenido entre la llave que abre tras `selector` y su llave de cierre. */
function blockAfter(source: string, selector: string): string {
  const start = source.indexOf(selector);
  expect(start, selector).toBeGreaterThanOrEqual(0);
  const open = source.indexOf("{", start);
  let depth = 0;
  for (let i = open; i < source.length; i++) {
    if (source[i] === "{") depth++;
    if (source[i] === "}" && --depth === 0) return source.slice(open + 1, i);
  }
  throw new Error(`Bloque sin cerrar: ${selector}`);
}

function expectReadable(palette: ScenePalette, minimum: number) {
  for (const background of [palette.skyFrom, palette.skyTo, palette.ground]) {
    expect(contrastRatio(palette.ink, background), `${palette.ink} sobre ${background}`).toBeGreaterThanOrEqual(minimum);
  }
}

describe("temas neutrales (FR-018, research R7)", () => {
  it("la escena neutral usa el fondo y la tinta de cada tema", () => {
    expect(neutralThemes.light).toEqual({ skyFrom: "#e6ecf0", skyTo: "#e6ecf0", ground: "#e6ecf0", ink: "#0f2433" });
    expect(neutralThemes.dark).toEqual({ skyFrom: "#121c26", skyTo: "#121c26", ground: "#121c26", ink: "#e3eaef" });
  });

  it.each(THEMES)("el texto de la escena neutral cumple AA en el tema %s", (theme) => {
    expectReadable(neutralThemes[theme], 4.5);
  });

  it.each(THEMES)("el texto, el acento, el foco y los bordes del tema %s tienen contraste suficiente", (theme) => {
    const tokens = themeTokens[theme];
    for (const background of [tokens.surface, tokens.background]) {
      for (const text of [tokens.ink, tokens.muted, tokens.accent, tokens.warning, tokens.error]) {
        expect(contrastRatio(text, background), `${text} sobre ${background}`).toBeGreaterThanOrEqual(4.5);
      }
      // Componentes de interfaz y foco: WCAG 1.4.11.
      for (const component of [tokens.focus, tokens.border]) {
        expect(contrastRatio(component, background), `${component} sobre ${background}`).toBeGreaterThanOrEqual(3);
      }
    }
  });

  it("los tokens coinciden con las variables de globals.css en ambos temas", () => {
    const light = variables(blockAfter(CSS, ":root"));
    const dark = variables(blockAfter(blockAfter(CSS, "@media (prefers-color-scheme: dark)"), ":root"));
    for (const [theme, css] of [["light", light], ["dark", dark]] as const) {
      for (const [name, value] of Object.entries(themeTokens[theme])) {
        expect(css[name], `--${name} (${theme})`).toBe(value);
      }
      expect(neutralThemes[theme].ground).toBe(themeTokens[theme].background);
      expect(neutralThemes[theme].ink).toBe(themeTokens[theme].ink);
    }
  });

  it("globals.css anula animaciones y transiciones con movimiento reducido (FR-023)", () => {
    const reduced = blockAfter(CSS, "@media (prefers-reduced-motion: reduce)");
    expect(reduced).toMatch(/\*\s*,\s*\*::before\s*,\s*\*::after/);
    expect(reduced).toMatch(/animation:\s*none\s*!important/);
    expect(reduced).toMatch(/transition:\s*none\s*!important/);
  });

  it("globals.css usa la fuente local en body (research R8)", () => {
    expect(blockAfter(CSS, "\nbody")).toMatch(/font-family:\s*var\(--font-sans\)/);
  });
});

const CONDITIONS = ["CLEAR", "PARTLY_CLOUDY", "CLOUDY", "FOG", "DRIZZLE", "RAIN", "SNOW", "THUNDERSTORM"] as const;
const DAYLIGHTS = ["day", "night"] as const;

describe("variante (data-model.md)", () => {
  const base = { measurementSystem: "METRIC", stale: false } as const;

  it("inicial, cargando y error son neutrales (FR-011, FR-012)", () => {
    expect(variantOf({ status: "idle" })).toEqual({ kind: "neutral" });
    expect(variantOf({ status: "loading" })).toEqual({ kind: "neutral" });
    expect(variantOf({ status: "error" })).toEqual({ kind: "neutral" });
  });

  it("sin condición es neutral (FR-008)", () => {
    expect(variantOf({ status: "loaded", weather: { ...base, isDay: true } })).toEqual({ kind: "neutral" });
  });

  it("usa isDay y, si falta, la variante de día (FR-009)", () => {
    expect(variantOf({ status: "loaded", weather: { ...base, condition: "RAIN", isDay: true } })).toEqual({
      kind: "condition",
      condition: "RAIN",
      daylight: "day",
    });
    expect(variantOf({ status: "loaded", weather: { ...base, condition: "RAIN", isDay: false } })).toEqual({
      kind: "condition",
      condition: "RAIN",
      daylight: "night",
    });
    expect(variantOf({ status: "loaded", weather: { ...base, condition: "FOG" } })).toEqual({
      kind: "condition",
      condition: "FOG",
      daylight: "day",
    });
  });
});

describe("paletas (research R6, SC-002, SC-003)", () => {
  it("tiene los valores de research R6", () => {
    expect(palettes.CLEAR.day).toEqual({ skyFrom: "#4f9fe6", skyTo: "#a9d6f5", ground: "#e8d9a0", ink: "#0f2433" });
    expect(palettes.CLEAR.night).toEqual({ skyFrom: "#0b1a3a", skyTo: "#26407a", ground: "#1b2a3f", ink: "#f4f8fb" });
    expect(palettes.RAIN.day).toEqual({ skyFrom: "#7891a8", skyTo: "#b3c3d1", ground: "#a9b7a3", ink: "#0f2433" });
    expect(palettes.THUNDERSTORM.night).toEqual({ skyFrom: "#120f24", skyTo: "#2e2a4a", ground: "#16141f", ink: "#f4f8fb" });
  });

  it("las 16 combinaciones y las 2 neutrales son distintas entre sí", () => {
    const all = [...CONDITIONS.flatMap((c) => DAYLIGHTS.map((d) => palettes[c][d])), neutralThemes.light, neutralThemes.dark];
    expect(new Set(all.map((p) => JSON.stringify(p))).size).toBe(18);
  });

  it.each(CONDITIONS.flatMap((c) => DAYLIGHTS.map((d) => [c, d] as const)))(
    "%s de %s cumple AA, también atenuada",
    (condition, daylight) => {
      expectReadable(palettes[condition][daylight], 4.5);
      expectReadable(dim(palettes[condition][daylight]), 4.5);
    },
  );
});

describe("atenuación (research R9)", () => {
  const palette = palettes.CLEAR.day;

  it("conserva la tinta y cambia el resto", () => {
    const dimmed = dim(palette);
    expect(dimmed.ink).toBe(palette.ink);
    expect(dimmed.skyFrom).not.toBe(palette.skyFrom);
    expect(dimmed.skyTo).not.toBe(palette.skyTo);
    expect(dimmed.ground).not.toBe(palette.ground);
  });

  it.each(CONDITIONS)("conserva la luminancia de %s", (condition) => {
    for (const daylight of DAYLIGHTS) {
      const original = palettes[condition][daylight];
      const dimmed = dim(original);
      for (const key of ["skyFrom", "skyTo", "ground"] as const) {
        expect(Math.abs(relativeLuminance(dimmed[key]) - relativeLuminance(original[key]))).toBeLessThan(0.01);
      }
    }
  });
});

describe("foco visible (FR-024, WCAG 1.4.11)", () => {
  it.each(CONDITIONS.flatMap((c) => DAYLIGHTS.map((d) => [c, d] as const)))(
    "el anillo de foco de la escena (ink) destaca sobre %s de %s, también atenuada",
    (condition, daylight) => {
      for (const palette of [palettes[condition][daylight], dim(palettes[condition][daylight])]) {
        for (const background of [palette.skyTo, palette.ground]) {
          expect(contrastRatio(palette.ink, background)).toBeGreaterThanOrEqual(3);
        }
      }
    },
  );

  it.each(THEMES)("el foco del tema %s destaca sobre la superficie y el fondo", (theme) => {
    const tokens = themeTokens[theme];
    expect(contrastRatio(tokens.focus, tokens.surface)).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(tokens.focus, tokens.background)).toBeGreaterThanOrEqual(3);
  });
});

describe("índice UV (004, research R4 y R5)", () => {
  const LEVELS: readonly UvLevel[] = ["LOW", "MODERATE", "HIGH", "VERY_HIGH", "EXTREME"];

  it.each([
    [0, "LOW"],
    [2, "LOW"],
    [3, "MODERATE"],
    [5, "MODERATE"],
    [6, "HIGH"],
    [7, "HIGH"],
    [8, "VERY_HIGH"],
    [10, "VERY_HIGH"],
    [11, "EXTREME"],
    [15, "EXTREME"],
  ] as const)("uvLevelOf(%i) es %s (FR-012)", (index, level) => {
    expect(uvLevelOf(index)).toBe(level);
  });

  it("las referencias y las etiquetas cubren los 5 niveles", () => {
    expect(Object.keys(uvReferenceColors).sort()).toEqual([...LEVELS].sort());
    expect(Object.keys(uvBadgeColors).sort()).toEqual([...LEVELS].sort());
  });

  it.each(LEVELS)("el relleno de %s está a ±10° de matiz de la referencia de la OMS (FR-012b)", (level) => {
    const delta = Math.abs(oklchHue(uvBadgeColors[level].fill) - oklchHue(uvReferenceColors[level]));
    expect(Math.min(delta, 360 - delta)).toBeLessThanOrEqual(10);
  });

  it.each(LEVELS)("el texto de %s cumple AA sobre su relleno", (level) => {
    const { fill, text } = uvBadgeColors[level];
    expect(contrastRatio(text, fill), `${text} sobre ${fill}`).toBeGreaterThanOrEqual(4.5);
  });

  it.each(THEMES)("el borde (--ink) se distingue de las superficies del tema %s (≥ 3:1)", (theme) => {
    const { ink, background, surface } = themeTokens[theme];
    expect(contrastRatio(ink, background)).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(ink, surface)).toBeGreaterThanOrEqual(3);
  });
});
