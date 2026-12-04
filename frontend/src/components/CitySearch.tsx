"use client";

import { useId, useState } from "react";
import { CityResultList } from "@/components/CityResultList";
import { ErrorMessage } from "@/components/ErrorMessage";
import { EmptyIcon, LoadingIcon, SearchIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import { useLatestRequest } from "@/lib/use-latest-request";

type City = components["schemas"]["City"];
type CitySearchPage = components["schemas"]["CitySearchPage"];

/** Mínimo de caracteres, sin contar los espacios de los extremos (FR-002). */
const MIN_QUERY_LENGTH = 3;

type SearchState =
  | { status: "idle" }
  | { status: "loading" }
  | {
      status: "loaded";
      query: string;
      items: City[];
      hasMore: boolean;
      /** Estado de la carga de la siguiente tanda (FR-009, FR-009a). */
      more: "idle" | "loading" | "failed";
    }
  | { status: "error" };

interface Props {
  onSelect: (city: City) => void;
  /** Cada cambio del texto, también por debajo de 3 caracteres (002: descarta la detección, FR-006). */
  onTextChange?: (text: string) => void;
}

async function fetchPage(query: string, offset: number, signal: AbortSignal): Promise<CitySearchPage> {
  const params = new URLSearchParams({ query, offset: String(offset) });
  const response = await fetch(`/api/cities?${params.toString()}`, { signal });
  if (!response.ok) throw new Error(String(response.status));
  return (await response.json()) as CitySearchPage;
}

/**
 * Cuadro de búsqueda. Busca desde el tercer carácter en cada cambio, sin Enter (FR-003, FR-004), y
 * la lista corresponde siempre al texto actual (Edge Cases, "Respuestas fuera de orden"). Cambiar
 * el texto vuelve a la primera tanda de 5.
 */
export function CitySearch({ onSelect, onTextChange }: Props) {
  const inputId = useId();
  const [text, setText] = useState("");
  const [state, setState] = useState<SearchState>({ status: "idle" });
  const { run, cancel } = useLatestRequest();

  function search(value: string) {
    setText(value);
    onTextChange?.(value);
    const query = value.trim();
    if (query.length < MIN_QUERY_LENGTH) {
      cancel();
      setState({ status: "idle" });
      return;
    }
    setState({ status: "loading" });
    run(
      (signal) => fetchPage(query, 0, signal),
      (page) => setState({ status: "loaded", query, items: page.items, hasMore: page.hasMore, more: "idle" }),
      () => setState({ status: "error" }),
    );
  }

  function loadMore() {
    if (state.status !== "loaded") return;
    const current = state;
    setState({ ...current, more: "loading" });
    run(
      (signal) => fetchPage(current.query, current.items.length, signal),
      (page) => setState({ ...current, items: [...current.items, ...page.items], hasMore: page.hasMore, more: "idle" }),
      // Si falla, se conservan los resultados ya mostrados (FR-009a).
      () => setState({ ...current, more: "failed" }),
    );
  }

  function select(city: City) {
    cancel();
    setState({ status: "idle" });
    onSelect(city);
  }

  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={inputId} className="text-sm font-semibold">
        {t("search.label")}
      </label>
      <div className="relative">
        <SearchIcon className="pointer-events-none absolute top-1/2 left-3 size-5 -translate-y-1/2 text-muted" />
        <input
          id={inputId}
          type="search"
          value={text}
          onChange={(event) => search(event.target.value)}
          placeholder={t("search.placeholder")}
          autoComplete="off"
          spellCheck={false}
          enterKeyHint="search"
          className="min-h-11 w-full rounded-md border border-border bg-surface pr-3 pl-10 text-base text-ink placeholder:text-muted"
        />
      </div>
      {/* Carga, vacío, error y resultados ocupan el mismo lugar, debajo del campo (003, FR-016). */}
      <div data-testid="search-results" className="flex flex-col gap-2 empty:hidden">
        {state.status === "loading" && (
          <p role="status" className="flex items-center gap-2 px-1 py-2 text-sm text-muted">
            <LoadingIcon className="size-4" />
            {t("search.loading")}
          </p>
        )}
        {state.status === "loaded" && state.items.length === 0 && (
          <p data-state="empty" className="flex items-center gap-2 rounded-md border border-dashed border-border bg-surface px-4 py-3 text-muted">
            <EmptyIcon />
            {t("search.noResults")}
          </p>
        )}
        {/* Fallo del proveedor: "Error interno" sin resultados (FR-021); la siguiente búsqueda reintenta. */}
        {state.status === "error" && <ErrorMessage className="px-1 py-2" />}
        {state.status === "loaded" && state.items.length > 0 && (
          <CityResultList
            items={state.items}
            onSelect={select}
            hasMore={state.hasMore}
            onLoadMore={loadMore}
            loadingMore={state.more === "loading"}
            loadMoreFailed={state.more === "failed"}
          />
        )}
      </div>
    </div>
  );
}
