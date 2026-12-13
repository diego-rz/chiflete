import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { DailyForecast } from "@/components/DailyForecast";
import { t } from "@/i18n/t";
import { forecast } from "./fixtures";

const loaded = { status: "loaded", forecast, generation: 1 } as const;
const noop = () => undefined;

function rows(): HTMLElement[] {
  return within(screen.getByRole("list")).getAllByRole("listitem");
}

describe("DailyForecast (004, US1)", () => {
  it("es una sección con el título Próximos días que la nombra", () => {
    render(<DailyForecast state={loaded} onRetry={noop} />);

    const heading = screen.getByRole("heading", { name: t("forecast.title") });
    expect(t("forecast.title")).toBe("Próximos días");
    expect(heading.id).not.toBe("");
    const section = screen.getByRole("region", { name: t("forecast.title") });
    expect(section.getAttribute("aria-labelledby")).toBe(heading.id);
  });

  it("muestra una fila por día en orden, empezando por Hoy", () => {
    render(<DailyForecast state={loaded} onRetry={noop} />);

    const items = rows();
    expect(items).toHaveLength(7);
    expect(within(items[0]).getByText(t("forecast.today"), { selector: "[aria-hidden='true']" })).toBeTruthy();
    expect(items[0].textContent).toContain("Hoy");
    expect(items[1].textContent).toContain("Sábado 5");
    expect(items[2].textContent).toContain("Domingo 6");
    expect(items[6].textContent).toContain("Jueves 10");
  });

  it("cada fila tiene el día corto visible y el largo para tecnologías de asistencia", () => {
    render(<DailyForecast state={loaded} onRetry={noop} />);

    const second = rows()[1];
    expect(within(second).getByText("Sáb 5").getAttribute("aria-hidden")).toBe("true");
    expect(within(second).getByText("Sábado 5").className).toContain("sr-only");
  });

  it("cada fila muestra el icono de día, la condición, la máxima, la mínima y la probabilidad", () => {
    render(<DailyForecast state={loaded} onRetry={noop} />);

    const today = rows()[0];
    expect(within(today).getByRole("img", { name: t("conditionIcon.CLOUDY.day") })).toBeTruthy();
    expect(within(today).getByText(t("condition.CLOUDY")).className).toContain("sr-only");
    expect(within(today).getByText(`24,8 ${t("unit.celsius")}`)).toBeTruthy();
    expect(within(today).getByText(`14,8 ${t("unit.celsius")}`)).toBeTruthy();
    expect(today.textContent).toContain(`${t("forecast.max")} 24,8 ${t("unit.celsius")}`);
    expect(today.textContent).toContain(`${t("forecast.min")} 14,8 ${t("unit.celsius")}`);
    expect(today.textContent).toContain(`${t("forecast.precipitationProbability")} 0 ${t("unit.percent")}`);
    expect(within(today).getByText(`0 ${t("unit.percent")}`)).toBeTruthy();

    const snow = rows()[4];
    expect(within(snow).getByRole("img", { name: t("conditionIcon.SNOW.day") })).toBeTruthy();
    expect(within(snow).getByText(`-10,2 ${t("unit.celsius")}`)).toBeTruthy();
  });

  it("los datos ausentes se muestran como - y sin condición se usa el icono neutro", () => {
    render(<DailyForecast state={loaded} onRetry={noop} />);

    const empty = rows()[3];
    expect(within(empty).getByRole("img", { name: t("conditionIcon.none") })).toBeTruthy();
    expect(within(empty).queryByRole("img", { name: /de día/ })).toBeNull();
    expect(empty.textContent).toContain(`${t("forecast.condition")} ${t("weather.missing")}`);
    expect(empty.textContent).toContain(`${t("forecast.max")} ${t("weather.missing")}`);
    expect(empty.textContent).toContain(`${t("forecast.min")} ${t("weather.missing")}`);
    expect(empty.textContent).toContain(`${t("forecast.precipitationProbability")} ${t("weather.missing")}`);
    expect(empty.textContent).not.toContain(t("unit.celsius"));
    expect(empty.textContent).not.toContain(t("unit.percent"));
  });

  it("mientras carga muestra Cargando pronóstico… y ninguna fila", () => {
    render(<DailyForecast state={{ status: "loading" }} onRetry={noop} />);

    expect(screen.getByRole("heading", { name: t("forecast.title") })).toBeTruthy();
    expect(screen.getByRole("status").textContent).toContain("Cargando pronóstico…");
    expect(screen.queryAllByRole("listitem")).toHaveLength(0);
  });

  it("con error no muestra ninguna fila", () => {
    render(<DailyForecast state={{ status: "error" }} onRetry={noop} />);

    expect(screen.queryAllByRole("listitem")).toHaveLength(0);
  });

  it("un pronóstico nuevo (otra generación) se muestra con todas las filas plegadas (FR-018a)", () => {
    const { rerender } = render(<DailyForecast state={loaded} onRetry={noop} />);
    fireEvent.click(within(rows()[0]).getByRole("button"));
    fireEvent.click(within(rows()[3]).getByRole("button"));
    expect(within(rows()[3]).getByRole("button").getAttribute("aria-expanded")).toBe("true");

    rerender(<DailyForecast state={{ ...loaded, generation: 2 }} onRetry={noop} />);

    for (const item of rows()) expect(within(item).getByRole("button").getAttribute("aria-expanded")).toBe("false");
  });

  describe("error (004, US3, FR-020)", () => {
    it("muestra No se pudo cargar el pronóstico como alerta, sin filas ni Error interno", () => {
      render(<DailyForecast state={{ status: "error" }} onRetry={noop} />);

      expect(screen.getByRole("heading", { name: t("forecast.title") })).toBeTruthy();
      expect(t("forecast.error")).toBe("No se pudo cargar el pronóstico");
      expect(screen.getByRole("alert").textContent).toBe(t("forecast.error"));
      expect(screen.queryAllByRole("listitem")).toHaveLength(0);
      expect(screen.queryByText(t("error.internal"))).toBeNull();
      expect(screen.queryByRole("status")).toBeNull();
    });

    it("Reintentar es un botón de al menos 44 × 44 px que llama a onRetry", () => {
      const onRetry = vi.fn();
      render(<DailyForecast state={{ status: "error" }} onRetry={onRetry} />);

      const retry = screen.getByRole("button", { name: t("forecast.retry") });
      expect(t("forecast.retry")).toBe("Reintentar");
      expect(retry.getAttribute("type")).toBe("button");
      expect(retry.className).toContain("min-h-11");
      expect(retry.className).toContain("min-w-11");
      fireEvent.click(retry);
      expect(onRetry).toHaveBeenCalledOnce();
    });

    it("mientras carga o con datos no hay mensaje de error ni Reintentar", () => {
      const { rerender } = render(<DailyForecast state={{ status: "loading" }} onRetry={noop} />);
      expect(screen.queryByRole("alert")).toBeNull();
      expect(screen.queryByRole("button", { name: t("forecast.retry") })).toBeNull();

      rerender(<DailyForecast state={loaded} onRetry={noop} />);
      expect(screen.queryByRole("alert")).toBeNull();
      expect(screen.queryByRole("button", { name: t("forecast.retry") })).toBeNull();
    });
  });
});

describe("DailyForecast con el servicio saturado (005, FR-014, FR-015, FR-018)", () => {
  const BUSY = "El servicio está saturado. Inténtalo de nuevo más tarde.";

  it("con kind busy el aviso sustituye a No se pudo cargar el pronóstico, como alerta, sin filas", () => {
    render(<DailyForecast state={{ status: "error", kind: "busy" }} onRetry={noop} />);

    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(screen.getByRole("alert").textContent).toBe(BUSY);
    expect(screen.queryByText(t("forecast.error"))).toBeNull();
    expect(screen.queryByText(t("error.internal"))).toBeNull();
    expect(screen.queryAllByRole("listitem")).toHaveLength(0);
  });

  it("con kind busy, Reintentar sigue siendo un botón de al menos 44 × 44 px que llama a onRetry", () => {
    const onRetry = vi.fn();
    render(<DailyForecast state={{ status: "error", kind: "busy" }} onRetry={onRetry} />);

    const retry = screen.getByRole("button", { name: t("forecast.retry") });
    expect(retry.className).toContain("min-h-11");
    expect(retry.className).toContain("min-w-11");
    fireEvent.click(retry);
    expect(onRetry).toHaveBeenCalledOnce();
  });

  it("con kind failure, o sin él, sigue mostrando el mensaje propio del pronóstico", () => {
    const { rerender } = render(<DailyForecast state={{ status: "error", kind: "failure" }} onRetry={noop} />);
    expect(screen.getByRole("alert").textContent).toBe(t("forecast.error"));

    rerender(<DailyForecast state={{ status: "error" }} onRetry={noop} />);
    expect(screen.getByRole("alert").textContent).toBe(t("forecast.error"));
  });
});
