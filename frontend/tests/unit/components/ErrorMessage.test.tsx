import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ErrorMessage } from "@/components/ErrorMessage";
import { t } from "@/i18n/t";

describe("ErrorMessage", () => {
  it("muestra Error interno como alerta, sin detalles técnicos", () => {
    render(<ErrorMessage />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
  });

  it("lleva un icono de error decorativo y sigue siendo una alerta (003, FR-015)", () => {
    const { container } = render(<ErrorMessage />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});
