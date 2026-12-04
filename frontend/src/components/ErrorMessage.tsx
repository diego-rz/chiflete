import { ErrorIcon } from "@/components/icons";
import { t } from "@/i18n/t";

interface Props {
  className?: string;
}

/** "Error interno", sin detalles técnicos ni el nombre del proveedor (FR-021 a FR-023). */
export function ErrorMessage({ className = "" }: Props) {
  return (
    <p role="alert" className={`flex items-center gap-2 text-sm font-semibold text-error ${className}`.trim()}>
      <ErrorIcon />
      {t("error.internal")}
    </p>
  );
}
