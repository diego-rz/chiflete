import { ErrorMessage } from "@/components/ErrorMessage";
import { LoadingIcon, MoreIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import type { FailureKind } from "@/lib/api-error";

interface Props {
  onClick: () => void;
  loading: boolean;
  /** La última carga falló: se muestra el error y el botón sigue disponible (FR-009a). */
  failed: boolean;
  /** Si el fallo fue por saturación, el aviso es el de servicio saturado (005, FR-014). */
  failureKind?: FailureKind;
}

/** Botón "Ver más resultados" (FR-009). */
export function LoadMoreButton({ onClick, loading, failed, failureKind }: Props) {
  return (
    <div className="flex flex-col gap-2 p-2">
      {failed && <ErrorMessage kind={failureKind} className="px-2" />}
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
