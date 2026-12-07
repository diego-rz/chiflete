import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { UvBadge } from "@/components/UvBadge";
import { t } from "@/i18n/t";
import { uvBadgeColors } from "@/lib/weather-presentation";

/** `#rrggbb` → `rgb(r, g, b)`, como lo normaliza el estilo en línea de jsdom. */
function rgb(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => Number.parseInt(hex.slice(i, i + 2), 16));
  return `rgb(${r}, ${g}, ${b})`;
}

describe("UvBadge (004, FR-012, FR-012b)", () => {
  it("muestra el número y el nivel con los colores de la OMS y el borde de tinta", () => {
    render(<UvBadge uvIndex={9} />);

    const badge = screen.getByTestId("uv-badge");
    expect(badge.textContent).toContain("9");
    expect(screen.getByText(t("uvLevel.VERY_HIGH"))).toBeTruthy();
    expect(t("uvLevel.VERY_HIGH")).toBe("Muy alto");
    expect(badge.style.backgroundColor).toBe(rgb(uvBadgeColors.VERY_HIGH.fill));
    expect(badge.style.color).toBe(rgb(uvBadgeColors.VERY_HIGH.text));
    expect(badge.style.borderColor).toBe("var(--ink)");
    expect(badge.dataset.level).toBe("VERY_HIGH");
  });

  it("el texto accesible incluye Índice UV, el número y el nivel", () => {
    render(<UvBadge uvIndex={9} />);

    const text = (screen.getByTestId("uv-badge").textContent ?? "").replace(/\s+/g, " ").trim();
    expect(text).toBe(`${t("forecast.uv")} 9 ${t("uvLevel.VERY_HIGH")}`);
  });

  it("el cero es Bajo, no ausente", () => {
    render(<UvBadge uvIndex={0} />);

    expect(screen.getByTestId("uv-badge").dataset.level).toBe("LOW");
    expect(screen.getByText(t("uvLevel.LOW"))).toBeTruthy();
  });

  it("sin índice muestra - sin etiqueta ni color", () => {
    const { container } = render(<UvBadge uvIndex={undefined} />);

    expect(screen.queryByTestId("uv-badge")).toBeNull();
    expect(container.textContent).toContain(t("weather.missing"));
    for (const level of ["LOW", "MODERATE", "HIGH", "VERY_HIGH", "EXTREME"] as const) {
      expect(container.textContent).not.toContain(t(`uvLevel.${level}`));
    }
    expect(container.querySelector("[style]")).toBeNull();
  });
});
