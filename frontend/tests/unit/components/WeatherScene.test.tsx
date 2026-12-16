import { readFileSync } from "node:fs";
import { render, screen } from "@testing-library/react";
import { renderToString } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { WeatherScene } from "@/components/WeatherScene";
import { t } from "@/i18n/t";
import { dim, palettes } from "@/lib/weather-presentation";
import { cordoba, weather } from "./fixtures";

const CONDITIONS = ["CLEAR", "PARTLY_CLOUDY", "CLOUDY", "FOG", "DRIZZLE", "RAIN", "SNOW", "THUNDERSTORM"] as const;
const noop = () => undefined;

function scene(container: HTMLElement): HTMLElement {
  const element = container.querySelector<HTMLElement>("[data-condition]");
  expect(element).not.toBeNull();
  return element!;
}

describe("WeatherScene (US1)", () => {
  it("presenta la condición, el día/noche, el icono y la paleta de la variante", () => {
    const { container } = render(
      <WeatherScene
        view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "CLEAR", isDay: false } }}
        onRefresh={noop}
      />,
    );
    const element = scene(container);

    expect(element.dataset.condition).toBe("CLEAR");
    expect(element.dataset.daylight).toBe("night");
    expect(element.dataset.stale).toBe("false");
    expect(screen.getByText(t("condition.CLEAR"))).toBeTruthy();
    expect(screen.getByText(t("daylight.night"))).toBeTruthy();
    expect(screen.getByRole("img", { name: t("conditionIcon.CLEAR.night") })).toBeTruthy();
    const illustration = container.querySelector("[data-illustration]");
    expect(illustration?.getAttribute("aria-hidden")).toBe("true");
    expect(illustration?.getAttribute("data-illustration")).toBe("CLEAR-night");
    const style = element.getAttribute("style") ?? "";
    expect(style).toContain("--sky-from: #0b1a3a");
    expect(style).toContain("--sky-to: #26407a");
    expect(style).toContain("--ground: #1b2a3f");
    expect(style).toContain("--ink: #f4f8fb");
  });

  it("el nombre de la condición va antes que la temperatura (FR-006)", () => {
    render(
      <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "RAIN", isDay: true } }} onRefresh={noop} />,
    );
    const name = screen.getByText(t("condition.RAIN"));
    const temperature = screen.getByText(`20,8 ${t("unit.celsius")}`);
    expect(name.compareDocumentPosition(temperature) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("sin condición usa la presentación neutral y muestra - como nombre (FR-008)", () => {
    const { container } = render(<WeatherScene view={{ status: "loaded", city: cordoba, weather }} onRefresh={noop} />);
    const element = scene(container);

    expect(element.dataset.condition).toBe("none");
    expect(element.dataset.daylight).toBe("none");
    expect(screen.queryByRole("img")).toBeNull();
    expect(container.querySelector("[data-illustration]")?.getAttribute("data-illustration")).toBe("neutral");
    expect(screen.getByTestId("condition-name").textContent).toBe(t("weather.missing"));
  });

  it("con datos desactualizados se atenúa y mantiene el aviso (FR-010)", () => {
    const { container } = render(
      <WeatherScene
        view={{ status: "loaded", city: cordoba, weather: { ...weather, stale: true, condition: "CLEAR", isDay: true } }}
        onRefresh={noop}
      />,
    );
    const element = scene(container);
    const dimmed = dim(palettes.CLEAR.day);

    expect(element.dataset.stale).toBe("true");
    expect(element.getAttribute("style")).toContain(`--sky-from: ${dimmed.skyFrom}`);
    expect(element.getAttribute("style")).toContain(`--ground: ${dimmed.ground}`);
    const illustration = container.querySelector("[data-illustration]")!;
    expect(illustration.getAttribute("class")).toContain("grayscale");
    expect(illustration.outerHTML).not.toMatch(/animate-/);
    expect(screen.getByText(t("weather.stale"))).toBeTruthy();
  });

  it("al cargar o con error es neutral y no conserva la condición anterior (FR-011)", () => {
    const { container, rerender } = render(
      <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "RAIN" } }} onRefresh={noop} />,
    );
    expect(scene(container).dataset.condition).toBe("RAIN");

    rerender(<WeatherScene view={{ status: "loading", city: cordoba }} onRefresh={noop} />);
    expect(scene(container).dataset.condition).toBe("none");
    expect(screen.queryByText(t("condition.RAIN"))).toBeNull();
    expect(screen.getByText(t("weather.loading"))).toBeTruthy();

    rerender(<WeatherScene view={{ status: "error", city: cordoba }} onRefresh={noop} />);
    expect(scene(container).dataset.condition).toBe("none");
    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
  });

  it("antes de elegir ciudad muestra solo el cielo neutral, sin nombre de condición (FR-012)", () => {
    const { container } = render(<WeatherScene view={{ status: "idle" }} onRefresh={noop} />);

    expect(scene(container).dataset.condition).toBe("none");
    expect(screen.queryByTestId("condition-name")).toBeNull();
    expect(screen.queryByRole("region")).toBeNull();
  });

  it("cada combinación monta su propia ilustración", () => {
    const seen = new Set<string>();
    for (const condition of CONDITIONS) {
      for (const isDay of [true, false]) {
        const { container, unmount } = render(
          <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition, isDay } }} onRefresh={noop} />,
        );
        const illustration = container.querySelector("[data-illustration]")!;
        seen.add(illustration.getAttribute("data-illustration")!);
        unmount();
      }
    }
    expect(seen.size).toBe(16);
  });

  it("el fundido entre variantes solo existe con motion-safe", () => {
    const { container } = render(
      <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "SNOW" } }} onRefresh={noop} />,
    );
    const classes = [...container.querySelectorAll("[class]")].flatMap((e) => (e.getAttribute("class") ?? "").split(/\s+/));
    const animated = classes.filter((c) => /animate-|transition/.test(c));
    expect(animated.length).toBeGreaterThan(0);
    expect(animated.every((c) => c.startsWith("motion-safe:"))).toBe(true);
  });

  describe("accesibilidad (US3, FR-020, FR-021)", () => {
    it("es una región con el nombre de la ciudad y la condición es texto del DOM", () => {
      render(
        <WeatherScene
          view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "FOG", isDay: false } }}
          onRefresh={noop}
        />,
      );

      expect(screen.getByRole("region", { name: "Córdoba" })).toBeTruthy();
      expect(screen.getByTestId("condition-name").textContent).toBe(t("condition.FOG"));
      expect(screen.getByText(t("daylight.night")).tagName.toLowerCase()).toBe("p");
    });

    it("mientras carga el indicador es un estado", () => {
      render(<WeatherScene view={{ status: "loading", city: cordoba }} onRefresh={noop} />);

      expect(screen.getByRole("status").textContent).toContain(t("weather.loading"));
    });

    it("ninguna ilustración ni dibujo decorativo es enfocable", () => {
      const { container } = render(
        <WeatherScene
          view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "THUNDERSTORM", isDay: true } }}
          onRefresh={noop}
        />,
      );

      for (const svg of container.querySelectorAll('svg[aria-hidden="true"]')) {
        expect(svg.getAttribute("focusable")).toBe("false");
        expect(svg.hasAttribute("tabindex")).toBe(false);
      }
    });
  });
});


describe("WeatherScene con el servicio saturado (005, FR-014, FR-018)", () => {
  it("con kind busy la ficha avisa de la saturación, sigue siendo neutral y se anuncia como alerta", () => {
    const { container } = render(
      <WeatherScene view={{ status: "error", kind: "busy", city: cordoba }} onRefresh={noop} />,
    );

    expect(scene(container).dataset.condition).toBe("none");
    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(screen.getByRole("alert").textContent).toBe("El servicio está saturado. Inténtalo de nuevo más tarde.");
    expect(screen.queryByText(t("error.internal"))).toBeNull();
    expect(screen.getByRole("button", { name: t("weather.refresh") })).toBeTruthy();
  });

  it("con kind failure muestra Error interno", () => {
    render(<WeatherScene view={{ status: "error", kind: "failure", city: cordoba }} onRefresh={noop} />);

    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
  });
});


describe("escena neutral sin estilo en línea (005, US4, FR-031, FR-039)", () => {
  // El HTML que escribe el servidor no puede llevar `style`: la política de recursos no lo admite
  // (`style-src` sin relajación). Los estilos que React aplica desde JavaScript no están sujetos a ella.
  const neutralViews = [
    ["antes de elegir ciudad", { status: "idle" }],
    ["cargando", { status: "loading", city: cordoba }],
    ["con error", { status: "error", city: cordoba }],
    ["sin condición", { status: "loaded", city: cordoba, weather }],
  ] as const;

  it.each(neutralViews)("%s: la escena neutral no escribe style, usa su clase", (_name, view) => {
    const { container } = render(<WeatherScene view={view} onRefresh={noop} />);
    const element = scene(container);

    expect(element.hasAttribute("style")).toBe(false);
    expect(element.classList.contains("scene-neutral")).toBe(true);
  });

  it("neutral o no, la escena conserva las clases completas del degradado y de la tinta", () => {
    for (const view of [
      { status: "idle" },
      { status: "loaded", city: cordoba, weather: { ...weather, condition: "RAIN" } },
    ] as const) {
      const { container, unmount } = render(<WeatherScene view={view} onRefresh={noop} />);
      const classes = scene(container).className.split(/\s+/);

      expect(classes).toEqual(expect.arrayContaining(["bg-linear-to-b", "from-(--sky-from)", "to-(--sky-to)", "text-(--ink)"]));
      unmount();
    }
  });

  it("el HTML del servidor de la escena inicial no contiene ningún atributo style", () => {
    const html = renderToString(<WeatherScene view={{ status: "idle" }} onRefresh={noop} />);

    expect(html).toContain("scene-neutral");
    expect(html).not.toMatch(/\sstyle=/);
  });

  it("las escenas con condición siguen fijando su paleta por variables, sin la clase neutral", () => {
    const { container } = render(
      <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "RAIN", isDay: true } }} onRefresh={noop} />,
    );
    const element = scene(container);

    expect(element.classList.contains("scene-neutral")).toBe(false);
    expect(element.style.getPropertyValue("--sky-from")).toBe(palettes.RAIN.day.skyFrom);
  });

  it("al pasar de una condición a la neutral se retira la paleta anterior", () => {
    const { container, rerender } = render(
      <WeatherScene view={{ status: "loaded", city: cordoba, weather: { ...weather, condition: "RAIN" } }} onRefresh={noop} />,
    );
    expect(scene(container).style.getPropertyValue("--sky-from")).not.toBe("");

    rerender(<WeatherScene view={{ status: "loading", city: cordoba }} onRefresh={noop} />);

    expect(scene(container).style.getPropertyValue("--sky-from")).toBe("");
    expect(scene(container).classList.contains("scene-neutral")).toBe(true);
  });

  it("globals.css da a la clase los mismos valores de antes: el fondo del tema en cielo y suelo", () => {
    const css = readFileSync("src/app/globals.css", "utf8");
    const rule = /\.scene-neutral\s*\{([^}]*)\}/.exec(css)?.[1] ?? "";
    const declarations = Object.fromEntries([...rule.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map((m) => [m[1], m[2]!.trim()]));

    expect(declarations).toEqual({
      "--sky-from": "var(--background)",
      "--sky-to": "var(--background)",
      "--ground": "var(--background)",
    });
  });
});
