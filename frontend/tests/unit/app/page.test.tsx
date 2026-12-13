import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Home from "@/app/page";
import { t } from "@/i18n/t";
import { locate } from "@/lib/geolocation";
import { cordoba, type DailyForecast, forecast, jsonResponse, sanJuan, weather } from "../components/fixtures";

vi.mock("@/lib/geolocation", () => ({
  locate: vi.fn(),
  isGeolocationAvailable: () => true,
  useGeolocationAvailable: () => true,
}));

const locateMock = vi.mocked(locate);

/** Pronóstico de San Juan, distinguible del de Córdoba por la máxima de hoy. */
const sanJuanForecast = {
  ...forecast,
  days: forecast.days.map((day, i) => (i === 0 ? { ...day, temperatureMax: 30.1 } : day)),
} satisfies DailyForecast;

/** Respuesta retenida hasta llamar a `release`. */
interface Held {
  release: () => void;
}

describe("página: pronóstico diario (004, US1)", () => {
  const fetchMock = vi.fn<typeof fetch>();
  /** Rutas cuya respuesta se retiene; la clave es el prefijo de la URL. */
  let held: Map<string, Held[]>;
  let holdPrefixes: Set<string>;
  /** Rutas que fallan con el estado indicado; la clave es el prefijo de la URL. */
  let failures: Map<string, number>;

  function respond(url: string): Response {
    for (const [prefix, status] of failures) {
      if (url.startsWith(prefix)) return jsonResponse({ code: "PROVIDER_UNAVAILABLE" }, status);
    }
    if (url.startsWith("/api/cities")) return jsonResponse({ items: [cordoba, sanJuan], hasMore: false });
    if (url.startsWith("/api/nearest-city")) return jsonResponse({ city: cordoba, distance: 1.7 });
    if (url.startsWith("/api/current-weather")) return jsonResponse(weather);
    if (url.startsWith("/api/daily-forecast")) {
      return jsonResponse(url.includes(String(sanJuan.latitude)) ? sanJuanForecast : forecast);
    }
    return jsonResponse({ code: "INVALID_REQUEST" }, 400);
  }

  beforeEach(() => {
    held = new Map();
    holdPrefixes = new Set();
    failures = new Map();
    fetchMock.mockReset();
    fetchMock.mockImplementation((input) => {
      const url = String(input);
      const prefix = [...holdPrefixes].find((p) => url.startsWith(p));
      if (prefix === undefined) return Promise.resolve(respond(url));
      return new Promise<Response>((resolve) => {
        const list = held.get(prefix) ?? [];
        list.push({ release: () => resolve(respond(url)) });
        held.set(prefix, list);
      });
    });
    vi.stubGlobal("fetch", fetchMock);
    locateMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  /** La búsqueda sale 300 ms después del último cambio del texto (005, FR-012): se deja pasar algo más. */
  const SEARCH_WAIT_MS = 350;

  async function settle(ms = 0) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, ms));
    });
  }

  async function choose(name: string) {
    const input = screen.getByLabelText(t("search.label"));
    fireEvent.change(input, { target: { value: "" } });
    fireEvent.change(input, { target: { value: name.slice(0, 3) } });
    await settle(SEARCH_WAIT_MS);
    fireEvent.click(screen.getAllByRole("button", { name: new RegExp(name) })[0]);
    await settle();
  }

  async function release(prefix: string) {
    holdPrefixes.delete(prefix);
    for (const entry of held.get(prefix) ?? []) entry.release();
    held.delete(prefix);
    await settle();
  }

  function calls(prefix: string): string[] {
    return fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith(prefix));
  }

  function forecastSection(): HTMLElement | null {
    return screen.queryByRole("region", { name: t("forecast.title") });
  }

  function forecastRows(): HTMLElement[] {
    const section = forecastSection();
    return section === null ? [] : within(section).queryAllByRole("listitem");
  }

  it("al elegir una ciudad pide el clima y el pronóstico con sus coordenadas, en paralelo", async () => {
    holdPrefixes.add("/api/current-weather");
    holdPrefixes.add("/api/daily-forecast");
    render(<Home />);

    await choose("Córdoba");

    const query = "latitude=-31.4135&longitude=-64.18105";
    expect(calls("/api/current-weather")).toEqual([`/api/current-weather?${query}`]);
    expect(calls("/api/daily-forecast")).toEqual([`/api/daily-forecast?${query}`]);
    expect(forecastSection()).not.toBeNull();
    expect(within(forecastSection() as HTMLElement).getByRole("status").textContent).toContain(t("forecast.loading"));
  });

  it("el pronóstico aparece aunque el clima actual siga cargando (FR-019)", async () => {
    holdPrefixes.add("/api/current-weather");
    render(<Home />);

    await choose("Córdoba");

    expect(forecastRows()).toHaveLength(7);
    expect(screen.getByText(t("weather.loading"))).toBeTruthy();
  });

  it("el clima actual aparece aunque el pronóstico siga cargando (FR-019)", async () => {
    holdPrefixes.add("/api/daily-forecast");
    render(<Home />);

    await choose("Córdoba");

    expect(screen.getByText(`20,8 ${t("unit.celsius")}`)).toBeTruthy();
    expect(forecastRows()).toHaveLength(0);
    expect(within(forecastSection() as HTMLElement).getByRole("status").textContent).toContain(t("forecast.loading"));
  });

  it("Actualizar vuelve a pedir el clima y el pronóstico (FR-018)", async () => {
    render(<Home />);
    await choose("Córdoba");
    expect(forecastRows()).toHaveLength(7);

    fireEvent.click(screen.getByRole("button", { name: t("weather.refresh") }));
    await settle();

    expect(calls("/api/current-weather")).toHaveLength(2);
    expect(calls("/api/daily-forecast")).toHaveLength(2);
    expect(calls("/api/daily-forecast")[1]).toBe("/api/daily-forecast?latitude=-31.4135&longitude=-64.18105");
  });

  it("al cambiar de ciudad durante la carga nunca se ve el pronóstico de la anterior (FR-017)", async () => {
    holdPrefixes.add("/api/daily-forecast");
    render(<Home />);
    await choose("Córdoba");

    // San Juan responde enseguida; la respuesta retenida de Córdoba llega después.
    holdPrefixes.delete("/api/daily-forecast");
    await choose("San Juan");
    expect(forecastRows()).toHaveLength(7);
    expect(forecastSection()?.textContent).toContain(`30,1 ${t("unit.celsius")}`);

    await release("/api/daily-forecast");

    expect(forecastSection()?.textContent).toContain(`30,1 ${t("unit.celsius")}`);
    expect(forecastSection()?.textContent).not.toContain(`24,8 ${t("unit.celsius")}`);
  });

  it("por ubicación, el pronóstico se pide con las coordenadas de la ciudad, nunca con las del usuario (FR-032)", async () => {
    locateMock.mockResolvedValue({ latitude: -31.43777, longitude: -64.21999 });
    render(<Home />);

    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();
    await settle();

    expect(forecastRows()).toHaveLength(7);
    expect(calls("/api/daily-forecast")).toEqual(["/api/daily-forecast?latitude=-31.4135&longitude=-64.18105"]);
    const others = fetchMock.mock.calls.filter(([input]) => !String(input).startsWith("/api/nearest-city"));
    expect(others.length).toBeGreaterThanOrEqual(2);
    for (const [input, init] of others) {
      const sent = `${String(input)} ${String(init?.body ?? "")}`;
      for (const trace of ["31.43777", "64.21999", "31.44", "64.22"]) expect(sent).not.toContain(trace);
    }
  });

  it("si falla la detección con una ciudad en pantalla, desaparecen la ficha y el pronóstico (FR-017a)", async () => {
    render(<Home />);
    await choose("Córdoba");
    expect(forecastRows()).toHaveLength(7);
    expect(screen.getByRole("heading", { name: "Córdoba" })).toBeTruthy();

    locateMock.mockRejectedValue("denied");
    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();

    expect(forecastSection()).toBeNull();
    expect(screen.queryByRole("heading", { name: "Córdoba" })).toBeNull();
    expect(screen.getByText(t("location.denied"))).toBeTruthy();
  });

  it("sin ciudad no hay sección del pronóstico", () => {
    render(<Home />);

    expect(forecastSection()).toBeNull();
  });

  describe("errores (004, US3)", () => {
    function forecastError(): HTMLElement | null {
      const section = forecastSection();
      return section === null ? null : within(section).queryByText(t("forecast.error"));
    }

    function retryButton(): HTMLElement {
      return within(forecastSection() as HTMLElement).getByRole("button", { name: t("forecast.retry") });
    }

    it("si solo falla el pronóstico, la ficha tiene sus datos y la sección su error (FR-020)", async () => {
      failures.set("/api/daily-forecast", 502);
      render(<Home />);

      await choose("Córdoba");

      expect(screen.getByText(`20,8 ${t("unit.celsius")}`)).toBeTruthy();
      expect(forecastError()).not.toBeNull();
      expect(retryButton()).toBeTruthy();
      expect(forecastRows()).toHaveLength(0);
      expect(screen.queryByText(t("error.internal"))).toBeNull();
    });

    it("Reintentar pide solo el pronóstico y muestra la carga en lugar del error (FR-021, FR-018a)", async () => {
      failures.set("/api/daily-forecast", 502);
      render(<Home />);
      await choose("Córdoba");
      expect(forecastError()).not.toBeNull();

      failures.clear();
      holdPrefixes.add("/api/daily-forecast");
      fireEvent.click(retryButton());
      await settle();

      expect(calls("/api/daily-forecast")).toHaveLength(2);
      expect(calls("/api/daily-forecast")[1]).toBe("/api/daily-forecast?latitude=-31.4135&longitude=-64.18105");
      expect(calls("/api/current-weather")).toHaveLength(1);
      expect(forecastError()).toBeNull();
      expect(within(forecastSection() as HTMLElement).getByRole("status").textContent).toContain(t("forecast.loading"));
      expect(screen.getByText(`20,8 ${t("unit.celsius")}`)).toBeTruthy();

      await release("/api/daily-forecast");

      expect(forecastRows()).toHaveLength(7);
      expect(calls("/api/current-weather")).toHaveLength(1);
      expect(screen.getByText(`20,8 ${t("unit.celsius")}`)).toBeTruthy();
    });

    it("si solo falla el clima, Error interno en la ficha y el pronóstico debajo (FR-022, FR-022a)", async () => {
      failures.set("/api/current-weather", 502);
      render(<Home />);

      await choose("Córdoba");

      expect(screen.getAllByText(t("error.internal"))).toHaveLength(1);
      expect(forecastRows()).toHaveLength(7);
      expect(forecastError()).toBeNull();
    });

    it("si fallan los dos se ven los dos mensajes, y Actualizar vuelve a pedir los dos", async () => {
      failures.set("/api/current-weather", 502);
      failures.set("/api/daily-forecast", 504);
      render(<Home />);
      await choose("Córdoba");

      expect(screen.getAllByText(t("error.internal"))).toHaveLength(1);
      expect(forecastError()).not.toBeNull();

      failures.clear();
      fireEvent.click(screen.getByRole("button", { name: t("weather.refresh") }));
      await settle();

      expect(calls("/api/current-weather")).toHaveLength(2);
      expect(calls("/api/daily-forecast")).toHaveLength(2);
      expect(screen.getByText(`20,8 ${t("unit.celsius")}`)).toBeTruthy();
      expect(forecastRows()).toHaveLength(7);
      expect(screen.queryByText(t("error.internal"))).toBeNull();
      expect(forecastError()).toBeNull();
    });

    it("un reintento que vuelve a fallar pasa por la carga y muestra otra vez el error con Reintentar", async () => {
      failures.set("/api/daily-forecast", 502);
      render(<Home />);
      await choose("Córdoba");

      holdPrefixes.add("/api/daily-forecast");
      fireEvent.click(retryButton());
      await settle();
      expect(forecastError()).toBeNull();
      expect(within(forecastSection() as HTMLElement).getByRole("status").textContent).toContain(t("forecast.loading"));

      await release("/api/daily-forecast");

      expect(forecastError()).not.toBeNull();
      expect(retryButton()).toBeTruthy();
      expect(calls("/api/daily-forecast")).toHaveLength(2);
      expect(calls("/api/current-weather")).toHaveLength(1);
    });
  });
});
