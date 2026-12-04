import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { LocationMessage } from "@/components/LocationMessage";
import { t } from "@/i18n/t";

describe("LocationMessage", () => {
  it("permiso denegado: lo explica e invita a buscar escribiendo (FR-012)", () => {
    render(<LocationMessage kind="denied" />);

    const message = screen.getByRole("status");
    expect(message.textContent).toBe(t("location.denied"));
    expect(message.textContent).toContain("escribiendo");
  });

  it("ubicación no disponible: lo explica e invita a buscar escribiendo (FR-013)", () => {
    render(<LocationMessage kind="unavailable" />);

    const message = screen.getByRole("status");
    expect(message.textContent).toBe(t("location.unavailable"));
    expect(message.textContent).toContain("escribiendo");
  });

  it("ninguna ciudad cerca: lo explica e invita a buscar escribiendo (FR-011b)", () => {
    render(<LocationMessage kind="noCity" />);

    const message = screen.getByRole("status");
    expect(message.textContent).toBe(t("location.noCity"));
    expect(message.textContent).toContain("escribiendo");
  });

  it("lleva un icono de aviso decorativo junto al texto (003, FR-015)", () => {
    const { container } = render(<LocationMessage kind="denied" />);

    expect(screen.getByRole("status").textContent).toBe(t("location.denied"));
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});
