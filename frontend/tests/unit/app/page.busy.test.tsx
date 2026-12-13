import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Home from "@/app/page";
import { t } from "@/i18n/t";
import { locate } from "@/lib/geolocation";
import { cordoba, forecast, jsonResponse, sanJuan, weather } from "../components/fixtures";

vi.mock("@/lib/geolocation", () => ({
  locate: vi.fn(),
  isGeolocationAvailable: () => true,
  useGeolocationAvailable: () => true,
}));

const locateMock = vi.mocked(locate);

const BUSY = "El servicio está saturado. Inténtalo de nuevo más tarde.";
const SEARCH_WAIT_MS = 350;

/**
 * Servicio saturado en la página (005, US1): cada lugar donde falla una operación muestra el aviso si
 * la respuesta es 503 con SERVICE_BUSY y conserva su forma de reintentar (FR-014, FR-015); nada
 * se reintenta solo (FR-016). Lo demás sigue siendo "Error interno" (SC-002).
 */
describe("página: servicio saturado (005, US1)", () => {
  const fetchMock = vi.fn<typeof fetch>();
  /** Estado y código con que responde cada ruta (prefijo de la URL); si no hay, responde bien. */
  let failures: Map<string, { status: number; code: string }>;

  const busy = { status: 503, code: "SERVICE_BUSY" };

  function respond(url: string): Response {
    for (const [prefix, failure] of failures) {
      if (url.startsWith(prefix)) return jsonResponse({ code: failure.code }, failure.status);
    }
    if (url.startsWith("/api/cities")) return jsonResponse({ items: [cordoba, sanJuan], hasMore: false });
    if (url.startsWith("/api/nearest-city")) return jsonResponse({ city: cordoba, distance: 1.7 });
    if (url.startsWith("/api/current-weather")) return jsonResponse(weather);
    if (url.startsWith("/api/daily-forecast")) return jsonResponse(forecast);
    return jsonResponse({ code: "INVALID_REQUEST" }, 400);
  }

  beforeEach(() => {
    failures = new Map();
    fetchMock.mockReset();
    fetchMock.mockImplementation(async (input) => respond(String(input)));
    vi.stubGlobal("fetch", fetchMock);
    locateMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function settle(ms = 0) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, ms));
    });
  }

  async function search(text: string) {
    fireEvent.change(screen.getByLabelText(t("search.label")), { target: { value: text } });
    await settle(SEARCH_WAIT_MS);
  }

  async function choose(name: string) {
    await search(name.slice(0, 3));
    fireEvent.click(screen.getAllByRole("button", { name: new RegExp(name) })[0]!);
    await settle();
  }

  const calls = (prefix: string) =>
    fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith(prefix));

  const forecastSection = () => screen.getByRole("region", { name: t("forecast.title") });
  const card = () => screen.getByRole("region", { name: "Córdoba" });

  it("la búsqueda saturada muestra el aviso, sin lista, y no se reintenta sola", async () => {
    failures.set("/api/cities", busy);
    render(<Home />);

    await search("cordoba");
    await settle(SEARCH_WAIT_MS * 2);

    expect(screen.getByRole("alert").textContent).toBe(BUSY);
    expect(screen.queryByRole("list")).toBeNull();
    expect(calls("/api/cities")).toHaveLength(1);
  });

  it("la ubicación saturada muestra el aviso, sin ficha, y el botón permite volver a intentarlo", async () => {
    failures.set("/api/nearest-city", busy);
    locateMock.mockResolvedValue({ latitude: -31.4, longitude: -64.2 });
    render(<Home />);

    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();

    expect(screen.getByRole("alert").textContent).toBe(BUSY);
    expect(screen.queryByRole("region")).toBeNull();
    failures.clear();
    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(card()).toBeTruthy();
  });

  it("la ubicación con otro fallo, o con 502 y SERVICE_BUSY, sigue siendo Error interno", async () => {
    locateMock.mockResolvedValue({ latitude: -31.4, longitude: -64.2 });
    render(<Home />);

    failures.set("/api/nearest-city", { status: 502, code: "SERVICE_BUSY" });
    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();
    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));

    failures.set("/api/nearest-city", { status: 503, code: "PROVIDER_UNAVAILABLE" });
    fireEvent.click(screen.getByRole("button", { name: t("location.use") }));
    await settle();
    expect(screen.getByRole("alert").textContent).toBe(t("error.internal"));
  });

  it("clima y pronóstico saturados: cada uno avisa en su lugar; Reintentar pide solo el pronóstico y Actualizar, los dos", async () => {
    failures.set("/api/current-weather", busy);
    failures.set("/api/daily-forecast", busy);
    render(<Home />);

    await choose("Córdoba");
    await settle(SEARCH_WAIT_MS);

    expect(within(card()).getByRole("alert").textContent).toBe(BUSY);
    expect(within(forecastSection()).getByRole("alert").textContent).toBe(BUSY);
    expect(screen.queryByText(t("forecast.error"))).toBeNull();
    expect(calls("/api/current-weather")).toHaveLength(1);
    expect(calls("/api/daily-forecast")).toHaveLength(1);

    fireEvent.click(within(forecastSection()).getByRole("button", { name: t("forecast.retry") }));
    await settle();
    expect(calls("/api/current-weather")).toHaveLength(1);
    expect(calls("/api/daily-forecast")).toHaveLength(2);

    failures.clear();
    fireEvent.click(within(card()).getByRole("button", { name: t("weather.refresh") }));
    await settle();
    expect(calls("/api/current-weather")).toHaveLength(2);
    expect(calls("/api/daily-forecast")).toHaveLength(3);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("solo el pronóstico saturado: la ficha conserva sus datos", async () => {
    failures.set("/api/daily-forecast", busy);
    render(<Home />);

    await choose("Córdoba");

    expect(within(card()).queryByRole("alert")).toBeNull();
    expect(within(forecastSection()).getByRole("alert").textContent).toBe(BUSY);
  });

  it("el pronóstico con otro fallo conserva su mensaje propio", async () => {
    failures.set("/api/daily-forecast", { status: 504, code: "PROVIDER_TIMEOUT" });
    render(<Home />);

    await choose("Córdoba");

    expect(within(forecastSection()).getByRole("alert").textContent).toBe(t("forecast.error"));
  });
});
