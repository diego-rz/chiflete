import { ErrorMessage } from "@/components/ErrorMessage";
import { LoadingIcon, MoreIcon } from "@/components/icons";
import { t } from "@/i18n/t";

interface Props {
  onClick: () => void;
  loading: boolean;
  /** La última carga falló: se muestra "Error interno" y el botón sigue disponible (FR-009a). */
  failed: boolean;
}

/** Botón "Ver más resultados" (FR-009). */
export function LoadMoreButton({ onClick, loading, failed }: Props) {
  return (
    <div className="flex flex-col gap-2 p-2">
      {failed && <ErrorMessage className="px-2" />}
      <button
        type="button"
        onClick={onClick}
        disabled={loading}
        aria-busy={loading}
        className="inline-flex min-h-11 min-w-11 w-full items-center justify-center gap-2 rounded-md px-4 font-semibold text-accent hover:bg-background disabled:opacity-70"
      >
        {loading ? <LoadingIcon /> : <MoreIcon />}
        {t("search.loadMore")}
      </button>
    </div>
  );
}
