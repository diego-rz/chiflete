import { describe, expect, it } from "vitest";
import { contrastRatio, oklchHue } from "./contrast";

describe("contrastRatio (WCAG 2.2)", () => {
  it("negro sobre blanco es 21:1", () => {
    expect(contrastRatio("#000000", "#ffffff")).toBeCloseTo(21, 2);
  });

  it("calcula valores intermedios", () => {
    expect(contrastRatio("#777777", "#ffffff")).toBeCloseTo(4.48, 2);
    expect(contrastRatio("#0f2433", "#7891a8")).toBeCloseTo(4.86, 2);
  });

  it("es simétrica", () => {
    expect(contrastRatio("#ffffff", "#777777")).toBe(contrastRatio("#777777", "#ffffff"));
  });

  it("acepta mayúsculas y minúsculas", () => {
    expect(contrastRatio("#0F2433", "#7891A8")).toBe(contrastRatio("#0f2433", "#7891a8"));
  });

  it("rechaza otros formatos", () => {
    expect(() => contrastRatio("#fff", "#000000")).toThrow();
    expect(() => contrastRatio("rgb(0,0,0)", "#000000")).toThrow();
  });
});

describe("oklchHue (sRGB → OKLab → OKLCH, 004)", () => {
  it("calcula el matiz en grados de colores de referencia", () => {
    expect(Math.abs(oklchHue("#289500") - 140.4)).toBeLessThanOrEqual(0.2);
    expect(Math.abs(oklchHue("#f7e400") - 103.4)).toBeLessThanOrEqual(0.2);
    expect(Math.abs(oklchHue("#6b49c8") - 290.6)).toBeLessThanOrEqual(0.2);
  });

  it("devuelve valores entre 0 y 360, también cerca del rojo y del magenta", () => {
    expect(Math.abs(oklchHue("#de0029") - 24.1)).toBeLessThanOrEqual(0.2);
    expect(Math.abs(oklchHue("#c578a9") - 342.0)).toBeLessThanOrEqual(0.2);
    expect(oklchHue("#ff0000")).toBeGreaterThanOrEqual(0);
    expect(oklchHue("#ff0000")).toBeLessThan(360);
  });

  it("acepta mayúsculas y rechaza otros formatos", () => {
    expect(oklchHue("#6B49C8")).toBe(oklchHue("#6b49c8"));
    expect(() => oklchHue("#fff")).toThrow();
  });
});
