import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { LoadMoreButton } from "@/components/LoadMoreButton";
import { t } from "@/i18n/t";

describe("LoadMoreButton", () => {
  it("es un botón de al menos 44 × 44 px que pide más resultados", () => {
    const onClick = vi.fn();
    render(<LoadMoreButton onClick={onClick} loading={false} failed={false} />);

    const button = screen.getByRole("button", { name: t("search.loadMore") });
    expect(button.className).toContain("min-h-11");
    expect(button.className).toContain("min-w-11");
    fireEvent.click(button);
    expect(onClick).toHaveBeenCalledOnce();
  });

  it("si la carga falló muestra Error interno y sigue disponible para reintentar", () => {
    const onClick = vi.fn();
    render(<LoadMoreButton onClick={onClick} loading={false} failed={true} />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
    fireEvent.click(screen.getByRole("button", { name: t("search.loadMore") }));
    expect(onClick).toHaveBeenCalledOnce();
  });

  it("mientras carga no se puede volver a pulsar", () => {
    render(<LoadMoreButton onClick={() => undefined} loading={true} failed={false} />);

    expect((screen.getByRole("button") as HTMLButtonElement).disabled).toBe(true);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("lleva un icono decorativo y conserva su nombre (003)", () => {
    render(<LoadMoreButton onClick={() => undefined} loading={false} failed={false} />);

    const button = screen.getByRole("button", { name: t("search.loadMore") });
    expect(button.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});

describe("LoadMoreButton con el servicio saturado (005, FR-014, FR-015, FR-018)", () => {
  const BUSY = "El servicio está saturado. Inténtalo de nuevo más tarde.";

  it("con failureKind busy avisa de la saturación, como alerta, y el botón sigue disponible", () => {
    const onClick = vi.fn();
    render(<LoadMoreButton onClick={onClick} loading={false} failed={true} failureKind="busy" />);

    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(screen.getByRole("alert").textContent).toBe(BUSY);
    expect(screen.queryByText(t("error.internal"))).toBeNull();
    const button = screen.getByRole("button", { name: t("search.loadMore") });
    expect((button as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(button);
    expect(onClick).toHaveBeenCalledOnce();
  });

  it("con failureKind failure, o sin él, sigue mostrando Error interno", () => {
    const { rerender } = render(
      <LoadMoreButton onClick={() => undefined} loading={false} failed={true} failureKind="failure" />,
    );
    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));

    rerender(<LoadMoreButton onClick={() => undefined} loading={false} failed={true} />);
    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
  });

  it("failureKind busy sin fallo no muestra nada", () => {
    render(<LoadMoreButton onClick={() => undefined} loading={false} failed={false} failureKind="busy" />);

    expect(screen.queryByRole("alert")).toBeNull();
  });
});
