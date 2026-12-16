/**
 * Presentación visual del clima (003, research R6, R7 y R9). Es la fuente única de los colores de
 * la escena y de los temas: la página los aplica como variables CSS y las pruebas verifican su
 * contraste. Los valores de `themeTokens` se repiten en `src/app/globals.css` (una prueba
 * comprueba que coinciden).
 */

import type { components } from "@/lib/api-types";

export type Theme = "light" | "dark";

/** Colores de una escena: degradado del cielo, suelo y color de todo su texto e iconos. */
export interface ScenePalette {
  skyFrom: string;
  skyTo: string;
  ground: string;
  ink: string;
}

/** Colores de las superficies de la interfaz fuera de la escena con condición (FR-018). */
export interface ThemeTokens {
  background: string;
  surface: string;
  ink: string;
  muted: string;
  border: string;
  accent: string;
  warning: string;
  error: string;
  focus: string;
}

export const themeTokens: Record<Theme, ThemeTokens> = {
  light: {
    background: "#e6ecf0",
    surface: "#f7f9fa",
    ink: "#0f2433",
    muted: "#44576a",
    border: "#728494",
    accent: "#1b64a3",
    warning: "#7a4f00",
    error: "#a3221b",
    focus: "#1b64a3",
  },
  dark: {
    background: "#121c26",
    surface: "#1b2733",
    ink: "#e3eaef",
    muted: "#a7b6c3",
    border: "#6b8193",
    accent: "#7ab8ec",
    warning: "#f0c36a",
    error: "#ff9b8f",
    focus: "#7ab8ec",
  },
};

/** Escena neutral: sigue el tema del sistema y no sugiere ningún tiempo (FR-008, FR-012). */
export const neutralThemes: Record<Theme, ScenePalette> = {
  light: flat(themeTokens.light),
  dark: flat(themeTokens.dark),
};

function flat(tokens: ThemeTokens): ScenePalette {
  return { skyFrom: tokens.background, skyTo: tokens.background, ground: tokens.background, ink: tokens.ink };
}

// ---------------------------------------------------------------------------------------------
// Condición (003, US1)

export type WeatherCondition = components["schemas"]["WeatherCondition"];
type CurrentWeather = components["schemas"]["CurrentWeather"];

export type Daylight = "day" | "night";

/** Clave de presentación: una condición con su variante, o la presentación neutral (data-model.md). */
export type ConditionVariant = { kind: "condition"; condition: WeatherCondition; daylight: Daylight } | { kind: "neutral" };

/** Lo que la escena sabe del clima: sin datos todavía, cargando, con error o cargado. */
export type WeatherView =
  | { status: "idle" }
  | { status: "loading" }
  | { status: "error" }
  | { status: "loaded"; weather: CurrentWeather };

/**
 * Neutral salvo con datos cargados que traen condición (FR-008, FR-011, FR-012). Sin `isDay` se usa
 * la variante de día (FR-009).
 */
export function variantOf(view: WeatherView): ConditionVariant {
  if (view.status !== "loaded" || view.weather.condition === undefined) return { kind: "neutral" };
  return { kind: "condition", condition: view.weather.condition, daylight: view.weather.isDay === false ? "night" : "day" };
}

/** Paletas de research R6, verificadas por contraste en weather-presentation.test.ts. */
export const palettes: Record<WeatherCondition, Record<Daylight, ScenePalette>> = {
  CLEAR: {
    day: { skyFrom: "#4f9fe6", skyTo: "#a9d6f5", ground: "#e8d9a0", ink: "#0f2433" },
    night: { skyFrom: "#0b1a3a", skyTo: "#26407a", ground: "#1b2a3f", ink: "#f4f8fb" },
  },
  PARTLY_CLOUDY: {
    day: { skyFrom: "#6aa6d8", skyTo: "#c3dcef", ground: "#dcd6b0", ink: "#0f2433" },
    night: { skyFrom: "#152447", skyTo: "#3a4d78", ground: "#1f2b3e", ink: "#f4f8fb" },
  },
  CLOUDY: {
    day: { skyFrom: "#9aa9b6", skyTo: "#cfd6dc", ground: "#c9c6b6", ink: "#0f2433" },
    night: { skyFrom: "#262e3a", skyTo: "#45505f", ground: "#232a33", ink: "#f4f8fb" },
  },
  FOG: {
    day: { skyFrom: "#bfc6cb", skyTo: "#e4e7e9", ground: "#d3d2cb", ink: "#0f2433" },
    night: { skyFrom: "#2b313b", skyTo: "#4a525d", ground: "#262b33", ink: "#f4f8fb" },
  },
  DRIZZLE: {
    day: { skyFrom: "#7f98ad", skyTo: "#b9c8d4", ground: "#b9c3b0", ink: "#0f2433" },
    night: { skyFrom: "#1d2a3a", skyTo: "#3c4c60", ground: "#1c2530", ink: "#f4f8fb" },
  },
  RAIN: {
    day: { skyFrom: "#7891a8", skyTo: "#b3c3d1", ground: "#a9b7a3", ink: "#0f2433" },
    night: { skyFrom: "#141f2e", skyTo: "#2f3f55", ground: "#151d27", ink: "#f4f8fb" },
  },
  SNOW: {
    day: { skyFrom: "#b8cde0", skyTo: "#eef3f8", ground: "#f2f5f8", ink: "#0f2433" },
    night: { skyFrom: "#1e2c45", skyTo: "#46597a", ground: "#34425a", ink: "#f4f8fb" },
  },
  THUNDERSTORM: {
    day: { skyFrom: "#3a4560", skyTo: "#5e6883", ground: "#4a535e", ink: "#f4f8fb" },
    night: { skyFrom: "#120f24", skyTo: "#2e2a4a", ground: "#16141f", ink: "#f4f8fb" },
  },
};

const DIM_AMOUNT = 0.7;

function channels(hex: string): number[] {
  return [1, 3, 5].map((i) => Number.parseInt(hex.slice(i, i + 2), 16));
}

function toHex(values: number[]): string {
  return `#${values.map((v) => Math.round(v).toString(16).padStart(2, "0")).join("")}`;
}

/** Luminancia relativa de WCAG 2.2. */
function luminance(hex: string): number {
  const weights = [0.2126, 0.7152, 0.0722];
  return channels(hex).reduce((sum, value, i) => {
    const c = value / 255;
    return sum + weights[i] * (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4);
  }, 0);
}

/** Mezcla un color al 70 % con el gris de su misma luminancia: pierde color, no contraste. */
function desaturate(hex: string): string {
  const l = luminance(hex);
  const gray = (l <= 0.0031308 ? 12.92 * l : 1.055 * l ** (1 / 2.4) - 0.055) * 255;
  return toHex(channels(hex).map((value) => value * (1 - DIM_AMOUNT) + gray * DIM_AMOUNT));
}

/** Versión atenuada para datos desactualizados (FR-010, research R9). La tinta no cambia. */
export function dim(palette: ScenePalette): ScenePalette {
  return {
    skyFrom: desaturate(palette.skyFrom),
    skyTo: desaturate(palette.skyTo),
    ground: desaturate(palette.ground),
    ink: palette.ink,
  };
}

/**
 * Variables CSS de la escena con condición; la paleta no depende del tema. La neutral no lleva ninguna: su
 * clase `scene-neutral` (`globals.css`) apunta al fondo del tema y hereda su `--ink`, así sigue la
 * preferencia del sistema sin JavaScript (FR-018) y el HTML del servidor no lleva `style`, que la política
 * de recursos no admite (005, US4, FR-031, FR-039).
 */
export type SceneVariables = Record<`--${string}`, string>;

export function sceneVariables(variant: ConditionVariant, stale: boolean): SceneVariables | undefined {
  if (variant.kind === "neutral") return undefined;
  const base = palettes[variant.condition][variant.daylight];
  const palette = stale ? dim(base) : base;
  return { "--sky-from": palette.skyFrom, "--sky-to": palette.skyTo, "--ground": palette.ground, "--ink": palette.ink };
}

// ---------------------------------------------------------------------------------------------
// Índice UV (004, US2)

/** Niveles de la escala de la OMS (FR-012, research R4). */
export type UvLevel = "LOW" | "MODERATE" | "HIGH" | "VERY_HIGH" | "EXTREME";

/** 0–2 bajo, 3–5 moderado, 6–7 alto, 8–10 muy alto y 11 o más extremo, sobre el entero del contrato. */
export function uvLevelOf(index: number): UvLevel {
  if (index <= 2) return "LOW";
  if (index <= 5) return "MODERATE";
  if (index <= 7) return "HIGH";
  if (index <= 10) return "VERY_HIGH";
  return "EXTREME";
}

/**
 * Colores de la guía de la OMS "Global Solar UV Index: A Practical Guide" (2002), tabla 4 y anexo D,
 * leídos del PDF publicado (research R5, T004).
 */
export const uvReferenceColors: Record<UvLevel, string> = {
  LOW: "#53b732",
  MODERATE: "#f8f100",
  HIGH: "#efa000",
  VERY_HIGH: "#de0029",
  EXTREME: "#c578a9",
};

/**
 * Relleno y texto de la etiqueta UV (research R5): el relleno es la referencia sin ajustar y el
 * texto, el que cumple 4,5:1 sobre él. No dependen del tema; el borde `--ink` la separa de la
 * superficie (FR-012b).
 */
export const uvBadgeColors: Record<UvLevel, { fill: string; text: string }> = {
  LOW: { fill: "#53b732", text: "#0f2433" },
  MODERATE: { fill: "#f8f100", text: "#0f2433" },
  HIGH: { fill: "#efa000", text: "#0f2433" },
  VERY_HIGH: { fill: "#de0029", text: "#ffffff" },
  EXTREME: { fill: "#c578a9", text: "#0f2433" },
};
