"use client";

import { type ReactNode, useId, useState } from "react";
import { ConditionIcon, NoConditionIcon } from "@/components/ConditionIcon";
import { MoreIcon } from "@/components/icons";
import { UvBadge } from "@/components/UvBadge";
import { type MessageKey, t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import { forecastDayLabel, formatNumber, toCardinal } from "@/lib/format";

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

/** Hora "HH:mm" del calendario de la ciudad tal como llega del contrato, con su indicación (FR-012a). */
function localTime(value: string | undefined): ReactNode {
  if (value === undefined) return t("weather.missing");
  return (
    <>
      <span className="tabular-nums">{value}</span>{" "}
      <span className="text-sm text-muted">{t("forecast.localTime")}</span>
    </>
  );
}

/** Un par etiqueta/valor del detalle. */
function Pair({ term, termHidden = false, children }: { term: MessageKey; termHidden?: boolean; children: ReactNode }) {
  return (
    <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
      <dt className="text-muted" aria-hidden={termHidden || undefined}>
        {t(term)}
      </dt>{" "}
      <dd>{children}</dd>
    </div>
  );
}

/**
 * Un día del pronóstico (004, FR-010, FR-011, research R7). El resumen (día, icono y nombre de la
 * condición, máxima, mínima y probabilidad de precipitación) es un botón de ancho completo que
 * despliega y pliega el detalle: patrón de disclosure de WAI-ARIA. Cada fila guarda su propio
 * estado y empieza plegada; el detalle aparece sin animación (FR-029).
 */
export function ForecastDayRow({ day, index }: Props) {
  const [expanded, setExpanded] = useState(false);
  const detailId = useId();
  const label = forecastDayLabel(day.date, index);
  return (
    <>
      <button
        type="button"
        aria-expanded={expanded}
        aria-controls={detailId}
        onClick={() => setExpanded((value) => !value)}
        className="flex min-h-11 w-full flex-wrap items-center gap-x-3 gap-y-1 px-4 py-2 text-left tabular-nums hover:bg-background"
      >
        <span className="w-14 shrink-0 font-semibold">
          <span aria-hidden="true">{label.short}</span>
          <span className="sr-only">{label.long}</span>
        </span>
        {/* El icono es la variante de día de 003: el pronóstico es del día completo (FR-014). */}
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
        <span className="ml-auto flex items-center gap-2 text-muted">
          <span>
            <span className="sr-only">{t("forecast.precipitationProbability")} </span>
            <span>{measure(day.precipitationProbability, "unit.percent")}</span>
          </span>
          <MoreIcon className={`size-5 ${expanded ? "rotate-180" : ""}`} />
        </span>
      </button>
      <div id={detailId} hidden={!expanded} className="px-4 pb-3">
        <dl className="flex flex-col gap-2">
          <Pair term="forecast.windMax">
            {measure(day.windSpeedMax, "unit.kmh")}{" "}
            <span className="sr-only">{t("forecast.windDirection")} </span>
            <span>{day.windDirection === undefined ? t("weather.missing") : t(toCardinal(day.windDirection))}</span>
          </Pair>
          {/* La etiqueta ya anuncia "Índice UV": el término visible no se repite al lector de pantalla. */}
          <Pair term="forecast.uv" termHidden>
            <UvBadge uvIndex={day.uvIndex} />
          </Pair>
          <Pair term="forecast.sunrise">{localTime(day.sunrise)}</Pair>
          <Pair term="forecast.sunset">{localTime(day.sunset)}</Pair>
        </dl>
      </div>
    </>
  );
}
