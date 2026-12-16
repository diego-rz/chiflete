import { ErrorIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import type { FailureKind } from "@/lib/api-error";

interface Props {
  /** `busy`: el servicio está saturado (005, FR-014); `failure` (por defecto): "Error interno". */
  kind?: FailureKind;
  className?: string;
}

/**
 * "Error interno", sin detalles técnicos ni el nombre del proveedor (FR-021 a FR-023), o el aviso de
 * servicio saturado, que ocupa su lugar y se anuncia igual (005, FR-014, FR-018).
 */
export function ErrorMessage({ kind = "failure", className = "" }: Props) {
  return (
    <p role="alert" className={`flex items-center gap-2 text-sm font-semibold text-error ${className}`.trim()}>
      <ErrorIcon />
      {t(kind === "busy" ? "error.busy" : "error.internal")}
    </p>
  );
}
