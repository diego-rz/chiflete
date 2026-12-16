import { LoadMoreButton } from "@/components/LoadMoreButton";
import { t } from "@/i18n/t";
import type { FailureKind } from "@/lib/api-error";
import type { components } from "@/lib/api-types";

type City = components["schemas"]["City"];

interface Props {
  items: City[];
  onSelect: (city: City) => void;
  /** Hay más resultados: se ofrece "Ver más resultados" (FR-009). */
  hasMore?: boolean;
  onLoadMore?: () => void;
  loadingMore?: boolean;
  loadMoreFailed?: boolean;
  /** Si la última carga falló por saturación (005, FR-014). */
  loadMoreFailureKind?: FailureKind;
}

/** "Provincia · País", sin separadores sobrantes si falta alguno (Edge Cases). */
export function cityRegion(city: City): string {
  return [city.province, city.country].filter(Boolean).join(t("list.separator"));
}

/** Resultados de búsqueda: nombre grande; provincia y país más pequeños y claros (FR-007). */
export function CityResultList({
  items,
  onSelect,
  hasMore = false,
  onLoadMore,
  loadingMore = false,
  loadMoreFailed = false,
  loadMoreFailureKind,
}: Props) {
  return (
    <div className="rounded-md border border-border bg-surface">
      <ul className="divide-y divide-border">
        {items.map((city) => {
          const region = cityRegion(city);
          return (
            <li key={city.id}>
              <button
                type="button"
                onClick={() => onSelect(city)}
                className="block min-h-11 min-w-11 w-full px-4 py-2 text-left hover:bg-background focus-visible:bg-background"
              >
                <span className="block text-lg font-semibold break-words">{city.name}</span>
                {region !== "" && <span className="block text-sm break-words text-muted">{region}</span>}
              </button>
            </li>
          );
        })}
      </ul>
      {hasMore && onLoadMore !== undefined && (
        <LoadMoreButton onClick={onLoadMore} loading={loadingMore} failed={loadMoreFailed} failureKind={loadMoreFailureKind} />
      )}
    </div>
  );
}
