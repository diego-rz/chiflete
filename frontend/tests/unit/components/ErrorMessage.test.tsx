import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ErrorMessage } from "@/components/ErrorMessage";
import messages from "@/i18n/messages/es.json";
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

describe("ErrorMessage de servicio saturado (005)", () => {
  // `kind` se pasa en un objeto para que esta prueba compile y falle por su aserción mientras
  // la propiedad no existe (tasks.md T021); con la propiedad, el tipo lo comprueba igual.
  // `className` va para que el objeto comparta alguna propiedad con las actuales (TS lo exige).
  const busy = { kind: "busy", className: "mt-3" } as const;
  const failure = { kind: "failure", className: "mt-3" } as const;
  const catalog = new Map<string, string>(Object.entries(messages));

  it("el catálogo guarda el texto de saturación literal, junto al de Error interno (005, FR-017)", () => {
    expect(catalog.get("error.busy")).toBe("El servicio está saturado. Inténtalo de nuevo más tarde.");
    expect(catalog.get("error.internal")).toBe("Error interno");
  });

  it("con kind busy el texto sale de error.busy del catálogo (005, FR-014, FR-017)", () => {
    render(<ErrorMessage {...busy} />);

    expect(screen.getByRole("alert").textContent).toBe(catalog.get("error.busy"));
    expect(screen.queryByText(t("error.internal"))).toBeNull();
  });

  it("se anuncia como alerta y lleva el icono decorativo, igual que el error al que sustituye (005, FR-018)", () => {
    const { container } = render(<ErrorMessage {...busy} />);

    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(screen.getByRole("alert").textContent).toBe(catalog.get("error.busy"));
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });

  it("con kind failure sigue mostrando Error interno, y no el de saturación (005, FR-014, SC-002)", () => {
    render(<ErrorMessage {...failure} />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
    expect(screen.queryByText(catalog.get("error.busy") ?? "sin texto")).toBeNull();
  });

  it("sin kind muestra Error interno, y no el de saturación (005, SC-002)", () => {
    render(<ErrorMessage />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
    expect(screen.queryByText(catalog.get("error.busy") ?? "sin texto")).toBeNull();
  });
});
