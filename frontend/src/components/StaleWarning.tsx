import { WarningIcon } from "@/components/icons";
import { t } from "@/i18n/t";

/** Advertencia visible de datos con más de 2 horas de antigüedad (FR-015). */
export function StaleWarning() {
  return (
    <p
      role="status"
      className="mb-2 flex items-center gap-2 self-start rounded-md border border-warning bg-surface px-3 py-2 text-sm font-semibold text-warning"
    >
      <WarningIcon />
      {t("weather.stale")}
    </p>
  );
}
