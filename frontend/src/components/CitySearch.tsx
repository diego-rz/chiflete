"use client";

import { useId, useState } from "react";
import { CityResultList } from "@/components/CityResultList";
import { ErrorMessage } from "@/components/ErrorMessage";
import { EmptyIcon, LoadingIcon, SearchIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import { failureKind, type FailureKind, fetchJson } from "@/lib/api-error";
import type { components } from "@/lib/api-types";
import { useLatestRequest } from "@/lib/use-latest-request";

type City = components["schemas"]["City"];
type CitySearchPage = components["schemas"]["CitySearchPage"];

/** Mínimo de caracteres, sin contar los espacios de los extremos (FR-002). */
const MIN_QUERY_LENGTH = 3;

/** Tiempo sin cambios en el texto antes de buscar (005, FR-012). "Ver más resultados" no espera. */
const SEARCH_DELAY_MS = 300;

type SearchState =
  | { status: "idle" }
  | { status: "loading" }
  | {
      status: "loaded";
      query: string;
      items: City[];
      hasMore: boolean;
      /** Estado de la carga de la siguiente tanda (FR-009, FR-009a). */
      more: "idle" | "loading" | "failed" | "busy";
    }
  | { status: "error"; kind: FailureKind };

interface Props {
  onSelect: (city: City) => void;
  /** Cada cambio del texto, también por debajo de 3 caracteres (002: descarta la detección, FR-006). */
  onTextChange?: (text: string) => void;
}

async function fetchPage(query: string, offset: number, signal: AbortSignal): Promise<CitySearchPage> {
  const params = new URLSearchParams({ query, offset: String(offset) });
  return fetchJson<CitySearchPage>(`/api/cities?${params.toString()}`, { signal });
}

/**
 * Cuadro de búsqueda. Busca desde el tercer carácter, sin Enter (FR-003), cuando pasan 300 ms sin
 * cambios en el texto (005, FR-012, excepción a FR-004). Desde cada cambio la lista anterior deja de
 * mostrarse y aparece la carga, también durante la espera; la lista corresponde siempre al texto
 * actual (Edge Cases, "Respuestas fuera de orden"). Cambiar el texto vuelve a la primera tanda de 5.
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
      (error) => setState({ status: "error", kind: failureKind(error) }),
      SEARCH_DELAY_MS,
    );
  }

  function loadMore() {
    if (state.status !== "loaded") return;
    const current = state;
    setState({ ...current, more: "loading" });
    run(
      (signal) => fetchPage(current.query, current.items.length, signal),
      (page) => setState({ ...current, items: [...current.items, ...page.items], hasMore: page.hasMore, more: "idle" }),
      // Si falla, se conservan los resultados ya mostrados (FR-009a), con el aviso que corresponda.
      (error) => setState({ ...current, more: failureKind(error) === "busy" ? "busy" : "failed" }),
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
        {/* Fallo del proveedor: "Error interno" (o el aviso de servicio saturado, 005) sin resultados
            (FR-021); la siguiente búsqueda reintenta. */}
        {state.status === "error" && <ErrorMessage kind={state.kind} className="px-1 py-2" />}
        {state.status === "loaded" && state.items.length > 0 && (
          <CityResultList
            items={state.items}
            onSelect={select}
            hasMore={state.hasMore}
            onLoadMore={loadMore}
            loadingMore={state.more === "loading"}
            loadMoreFailed={state.more === "failed" || state.more === "busy"}
            loadMoreFailureKind={state.more === "busy" ? "busy" : "failure"}
          />
        )}
      </div>
    </div>
  );
}
