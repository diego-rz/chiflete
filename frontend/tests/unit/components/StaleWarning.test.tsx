import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { StaleWarning } from "@/components/StaleWarning";
import { t } from "@/i18n/t";

describe("StaleWarning", () => {
  it("avisa de que los datos están desactualizados", () => {
    render(<StaleWarning />);

    expect(screen.getByRole("status").textContent).toBe(t("weather.stale"));
  });

  it("lleva un icono de aviso decorativo y sigue siendo un estado (003, FR-015)", () => {
    const { container } = render(<StaleWarning />);

    expect(screen.getByRole("status").textContent).toBe(t("weather.stale"));
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});
