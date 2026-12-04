import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LocateButton } from "@/components/LocateButton";
import { t } from "@/i18n/t";

function setAvailable(available: boolean) {
  Object.defineProperty(window, "isSecureContext", { value: true, configurable: true });
  if (available) {
    Object.defineProperty(navigator, "geolocation", { value: { getCurrentPosition: vi.fn() }, configurable: true });
  } else {
    Reflect.deleteProperty(navigator, "geolocation");
  }
}

describe("LocateButton", () => {
  beforeEach(() => setAvailable(true));
  afterEach(() => Reflect.deleteProperty(navigator, "geolocation"));

  it("muestra Usar mi ubicación y avisa al pulsarlo", () => {
    const onLocate = vi.fn();
    render(<LocateButton busy={false} onLocate={onLocate} />);

    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));

    expect(onLocate).toHaveBeenCalledTimes(1);
  });

  it("mientras busca está deshabilitado y lo indica", () => {
    const onLocate = vi.fn();
    render(<LocateButton busy onLocate={onLocate} />);

    const button = screen.getByRole("button", { name: t("location.use") });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByRole("status").textContent).toBe(t("location.locating"));
    fireEvent.click(button);
    expect(onLocate).not.toHaveBeenCalled();
  });

  it("sin detección de ubicación no se muestra (FR-003)", () => {
    setAvailable(false);
    render(<LocateButton busy={false} onLocate={() => undefined} />);

    expect(screen.queryByRole("button")).toBeNull();
  });

  it("lleva un icono decorativo y conserva su nombre (003)", () => {
    render(<LocateButton busy={false} onLocate={() => undefined} />);

    const button = screen.getByRole("button", { name: t("location.use") });
    expect(button.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});
