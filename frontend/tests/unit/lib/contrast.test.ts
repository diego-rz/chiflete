import { describe, expect, it } from "vitest";
import { contrastRatio } from "./contrast";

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
