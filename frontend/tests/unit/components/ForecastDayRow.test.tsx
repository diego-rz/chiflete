import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ForecastDayRow } from "@/components/ForecastDayRow";
import { t } from "@/i18n/t";
import { forecast } from "./fixtures";

const today = forecast.days[0];
const empty = forecast.days[3];

function row(): HTMLElement {
  return screen.getByRole("button");
}

function detail(): HTMLElement {
  const id = row().getAttribute("aria-controls");
  expect(id).toBeTruthy();
  const element = document.getElementById(id as string);
  expect(element).not.toBeNull();
  return element as HTMLElement;
}

/** Texto de un elemento con los espacios normalizados. */
function text(element: HTMLElement): string {
  return (element.textContent ?? "").replace(/\s+/g, " ").trim();
}

describe("ForecastDayRow: detalle desplegable (004, US2, research R7)", () => {
  it("la fila es un botón nativo plegado que controla el detalle oculto", () => {
    render(<ForecastDayRow day={today} index={0} />);

    expect(row().tagName).toBe("BUTTON");
    expect(row().getAttribute("type")).toBe("button");
    expect(row().getAttribute("aria-expanded")).toBe("false");
    expect(detail().hidden).toBe(true);
  });

  it("el nombre accesible del botón es el resumen del día", () => {
    render(<ForecastDayRow day={today} index={0} />);

    const name = text(row());
    expect(name).toContain(t("forecast.today"));
    expect(name).toContain(`${t("forecast.max")} 24,8 ${t("unit.celsius")}`);
    expect(within(row()).getByRole("img", { name: t("conditionIcon.CLOUDY.day") })).toBeTruthy();
  });

  it("al tocarla se despliega con viento, UV y amanecer/atardecer en hora local de la ciudad", () => {
    render(<ForecastDayRow day={today} index={0} />);

    fireEvent.click(row());

    expect(row().getAttribute("aria-expanded")).toBe("true");
    expect(detail().hidden).toBe(false);
    const content = text(detail());
    expect(content).toContain(t("forecast.windMax"));
    expect(content).toContain(`18 ${t("unit.kmh")}`);
    expect(content).toContain(`${t("forecast.windDirection")} ${t("cardinal.NE")}`);
    expect(within(detail()).getByTestId("uv-badge").dataset.level).toBe("VERY_HIGH");
    expect(content).toContain(`${t("forecast.sunrise")} 06:04 ${t("forecast.localTime")}`);
    expect(content).toContain(`${t("forecast.sunset")} 20:09 ${t("forecast.localTime")}`);
  });

  it("otro toque la pliega", () => {
    render(<ForecastDayRow day={today} index={0} />);

    fireEvent.click(row());
    fireEvent.click(row());

    expect(row().getAttribute("aria-expanded")).toBe("false");
    expect(detail().hidden).toBe(true);
  });

  it("los datos ausentes del detalle se muestran como -, sin hora local ni etiqueta UV", () => {
    render(<ForecastDayRow day={empty} index={3} />);

    expect(within(row()).getByRole("img", { name: t("conditionIcon.none") })).toBeTruthy();
    expect(text(row())).toContain(`${t("forecast.condition")} ${t("weather.missing")}`);
    fireEvent.click(row());
    const content = text(detail());
    expect(content).toContain(`${t("forecast.windMax")} ${t("weather.missing")}`);
    expect(content).toContain(`${t("forecast.windDirection")} ${t("weather.missing")}`);
    expect(content).toContain(`${t("forecast.sunrise")} ${t("weather.missing")}`);
    expect(content).toContain(`${t("forecast.sunset")} ${t("weather.missing")}`);
    expect(content).not.toContain(t("forecast.localTime"));
    expect(within(detail()).queryByTestId("uv-badge")).toBeNull();
  });

  it("sin dirección del viento muestra - y con velocidad cero muestra 0 km/h", () => {
    render(<ForecastDayRow day={{ date: "2026-12-05", windSpeedMax: 0 }} index={1} />);

    fireEvent.click(row());
    const content = text(detail());
    expect(content).toContain(`0 ${t("unit.kmh")}`);
    expect(content).toContain(`${t("forecast.windDirection")} ${t("weather.missing")}`);
  });

  it("la fila mide al menos 44 px de alto y ocupa todo el ancho", () => {
    render(<ForecastDayRow day={today} index={0} />);

    expect(row().className).toContain("min-h-11");
    expect(row().className).toContain("w-full");
  });

  it("el despliegue no tiene transición (FR-029)", () => {
    render(<ForecastDayRow day={today} index={0} />);

    fireEvent.click(row());
    expect(detail().className).not.toMatch(/transition|animate/);
    expect(row().innerHTML).not.toMatch(/transition|animate/);
  });
});
