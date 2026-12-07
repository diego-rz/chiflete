import { ConditionIcon, NoConditionIcon } from "@/components/ConditionIcon";
import { type MessageKey, t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import { forecastDayLabel, formatNumber } from "@/lib/format";

type ForecastDay = components["schemas"]["ForecastDay"];

interface Props {
  day: ForecastDay;
  /** Posición en el pronóstico: el primero es "Hoy" (FR-013). */
  index: number;
}

/** Valor con su unidad, o "-" si el proveedor no lo informa; 0 se muestra como 0 (FR-015). */
function measure(value: number | undefined, unit: MessageKey): string {
  return value === undefined ? t("weather.missing") : `${formatNumber(value)} ${t(unit)}`;
}

/**
 * Resumen de un día del pronóstico (004, FR-010): día, icono y nombre de la condición, máxima,
 * mínima y probabilidad de precipitación. El icono es la variante de día de 003, porque el
 * pronóstico es del día completo (FR-014). En una línea que pasa a dos si no cabe (320 px).
 */
export function ForecastDayRow({ day, index }: Props) {
  const label = forecastDayLabel(day.date, index);
  return (
    <div className="flex min-h-11 flex-wrap items-center gap-x-3 gap-y-1 px-4 py-2 tabular-nums">
      <span className="w-14 shrink-0 font-semibold">
        <span aria-hidden="true">{label.short}</span>
        <span className="sr-only">{label.long}</span>
      </span>
      {day.condition === undefined ? (
        <NoConditionIcon className="size-6 shrink-0" />
      ) : (
        <ConditionIcon condition={day.condition} daylight="day" className="size-6 shrink-0" />
      )}
      <span className="sr-only">{t("forecast.condition")} </span>
      <span className="sr-only">{day.condition === undefined ? t("weather.missing") : t(`condition.${day.condition}`)}</span>
      <span className="flex items-baseline gap-x-2">
        <span>
          <span className="sr-only">{t("forecast.max")} </span>
          <span className="font-semibold">{measure(day.temperatureMax, "unit.celsius")}</span>
        </span>
        <span className="text-muted">
          <span className="sr-only">{t("forecast.min")} </span>
          <span>{measure(day.temperatureMin, "unit.celsius")}</span>
        </span>
      </span>
      <span className="ml-auto text-muted">
        <span className="sr-only">{t("forecast.precipitationProbability")} </span>
        <span>{measure(day.precipitationProbability, "unit.percent")}</span>
      </span>
    </div>
  );
}
