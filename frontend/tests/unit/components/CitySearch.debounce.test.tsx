import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CitySearch } from "@/components/CitySearch";
import { t } from "@/i18n/t";
import { cordoba, jsonResponse, sanJuan } from "./fixtures";

/**
 * Espera de 300 ms antes de buscar (005, FR-012, SC-004). Con temporizadores falsos: el tiempo solo
 * pasa cuando la prueba lo hace pasar. La lista mostrada sigue correspondiendo al texto actual y,
 * con 3 caracteres o más, desde cada cambio la lista anterior deja de mostrarse y aparece la
 * indicación de carga, también durante la espera.
 */
describe("CitySearch: búsqueda tras 300 ms sin cambios", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.useFakeTimers();
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  function type(text: string) {
    fireEvent.change(screen.getByLabelText(t("search.label")), { target: { value: text } });
  }

  /** Deja pasar `ms` de tiempo falso y resuelve las promesas pendientes. */
  async function elapse(ms: number) {
    await act(async () => {
      await vi.advanceTimersByTimeAsync(ms);
    });
  }

  function searchedUrls(): string[] {
    return fetchMock.mock.calls.map(([url]) => String(url));
  }

  it("10 letras con menos de 300 ms entre ellas producen una sola búsqueda, con el texto final (005, FR-012, SC-004)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);
    const text = "cordobitas";

    for (let i = 1; i <= text.length; i += 1) {
      type(text.slice(0, i));
      if (i < text.length) await elapse(100);
    }
    expect(fetchMock).not.toHaveBeenCalled();

    await elapse(299);
    expect(fetchMock).not.toHaveBeenCalled();

    await elapse(1);
    expect(searchedUrls()).toEqual(["/api/cities?query=cordobitas&offset=0"]);

    await elapse(5000);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("list")).toBeTruthy();
  });

  it("cada cambio reinicia la espera: se cuentan 300 ms desde el último (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);

    type("cor");
    await elapse(200);
    type("cord");
    await elapse(200);
    expect(fetchMock).not.toHaveBeenCalled();

    await elapse(99);
    expect(fetchMock).not.toHaveBeenCalled();
    await elapse(1);
    expect(searchedUrls()).toEqual(["/api/cities?query=cord&offset=0"]);
  });

  it("con 3 caracteres, la carga aparece desde el cambio y la búsqueda sale a los 300 ms (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);

    type("cor");

    expect(fetchMock).not.toHaveBeenCalled();
    const slot = screen.getByTestId("search-results");
    expect(slot.contains(screen.getByRole("status"))).toBe(true);
    expect(screen.getByRole("status").textContent).toContain(t("search.loading"));

    await elapse(299);
    expect(screen.getByRole("status").textContent).toContain(t("search.loading"));
    expect(fetchMock).not.toHaveBeenCalled();

    await elapse(1);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(screen.queryByText(t("search.loading"))).toBeNull();
    expect(slot.contains(screen.getByRole("list"))).toBe(true);
  });

  it("la lista anterior desaparece desde el cambio, también durante la espera (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba, sanJuan], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);
    type("cor");
    await elapse(300);
    expect(screen.getByRole("list")).toBeTruthy();

    type("cord");

    expect(screen.queryByRole("list")).toBeNull();
    expect(screen.getByRole("status").textContent).toContain(t("search.loading"));
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await elapse(299);
    expect(screen.queryByRole("list")).toBeNull();
    expect(screen.getByRole("status").textContent).toContain(t("search.loading"));

    await elapse(1);
    expect(searchedUrls()).toEqual(["/api/cities?query=cor&offset=0", "/api/cities?query=cord&offset=0"]);
    expect(screen.getByRole("list")).toBeTruthy();
    expect(screen.queryByText(t("search.loading"))).toBeNull();
  });

  it("un mensaje anterior (Sin resultados) también desaparece desde el cambio (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);
    type("xyzqwv");
    await elapse(300);
    expect(screen.getByText(t("search.noResults"))).toBeTruthy();

    type("xyzqwvk");

    expect(screen.queryByText(t("search.noResults"))).toBeNull();
    expect(screen.getByRole("status").textContent).toContain(t("search.loading"));
  });

  it("con menos de 3 caracteres antes de los 300 ms no hay búsqueda ni carga (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);

    type("cor");
    await elapse(100);
    type("co");

    expect(screen.queryByText(t("search.loading"))).toBeNull();
    expect(screen.queryByRole("status")).toBeNull();

    await elapse(5000);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("list")).toBeNull();
    expect(screen.queryByText(t("search.loading"))).toBeNull();
  });

  it("borrar el texto durante la espera cancela la búsqueda pendiente (005, FR-012)", async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ items: [cordoba], hasMore: false }));
    render(<CitySearch onSelect={() => undefined} />);

    type("cordoba");
    await elapse(150);
    type("");
    await elapse(5000);

    expect(fetchMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("status")).toBeNull();
  });

  it("la lista mostrada corresponde siempre al texto actual aunque una respuesta anterior llegue tarde (005, FR-012)", async () => {
    const answers: ((response: Response) => void)[] = [];
    fetchMock.mockImplementation(() => new Promise<Response>((resolve) => answers.push(resolve)));
    render(<CitySearch onSelect={() => undefined} />);
    type("cor");
    await elapse(300);
    type("san");
    await elapse(300);
    expect(searchedUrls()).toEqual(["/api/cities?query=cor&offset=0", "/api/cities?query=san&offset=0"]);

    await act(async () => {
      answers[1]?.(jsonResponse({ items: [sanJuan], hasMore: false }));
      answers[0]?.(jsonResponse({ items: [cordoba], hasMore: false }));
    });

    expect(screen.getByRole("button", { name: /San Juan/ })).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Córdoba/ })).toBeNull();
  });

  describe("Ver más resultados", () => {
    const sanCities = Array.from({ length: 12 }, (_, i) => ({
      id: 100 + i,
      name: `San ${i + 1}`,
      country: "Argentina",
      latitude: -30 - i,
      longitude: -60,
    }));

    it("no espera: la tanda siguiente se pide al pulsar, sin dejar pasar tiempo (005, FR-012)", async () => {
      fetchMock.mockImplementation(async (input) => {
        const offset = Number(new URL(String(input), "http://localhost").searchParams.get("offset"));
        return jsonResponse({ items: sanCities.slice(offset, offset + 5), hasMore: sanCities.length > offset + 5 });
      });
      render(<CitySearch onSelect={() => undefined} />);
      type("san");
      await elapse(300);
      expect(fetchMock).toHaveBeenCalledTimes(1);

      await act(async () => {
        fireEvent.click(screen.getByRole("button", { name: t("search.loadMore") }));
      });

      expect(searchedUrls()).toEqual(["/api/cities?query=san&offset=0", "/api/cities?query=san&offset=5"]);
      expect(screen.getAllByRole("button").filter((b) => b.textContent?.startsWith("San "))).toHaveLength(10);
    });

    it("la lista ya mostrada no desaparece mientras se carga más (005, FR-012)", async () => {
      let answer!: (response: Response) => void;
      fetchMock.mockImplementationOnce(async () => jsonResponse({ items: sanCities.slice(0, 5), hasMore: true }));
      fetchMock.mockImplementationOnce(() => new Promise<Response>((resolve) => (answer = resolve)));
      render(<CitySearch onSelect={() => undefined} />);
      type("san");
      await elapse(300);

      await act(async () => {
        fireEvent.click(screen.getByRole("button", { name: t("search.loadMore") }));
      });

      expect(screen.getByRole("list")).toBeTruthy();
      expect(screen.getAllByRole("button").filter((b) => b.textContent?.startsWith("San "))).toHaveLength(5);
      await act(async () => {
        answer(jsonResponse({ items: sanCities.slice(5, 10), hasMore: true }));
      });
    });
  });
});
