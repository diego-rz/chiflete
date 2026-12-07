import { useId } from "react";
import { ForecastDayRow } from "@/components/ForecastDayRow";
import { LoadingIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import type { components } from "@/lib/api-types";

type Forecast = components["schemas"]["DailyForecast"];

/** Estado de la sección (data-model.md, "ForecastState"), sin la ciudad, que ya muestra la ficha. */
export type DailyForecastView =
  | { status: "loading" }
  | { status: "loaded"; forecast: Forecast; generation: number }
  | { status: "error" };

interface Props {
  state: DailyForecastView;
}

/**
 * "Próximos días" (004, FR-009): una tarjeta debajo de la escena, sobre el fondo del tema (research
 * R6), con una fila por día en orden cronológico. Mientras carga no muestra ningún dato anterior
 * (FR-017, FR-018a).
 */
export function DailyForecast({ state }: Props) {
  const headingId = useId();
  return (
    <section aria-labelledby={headingId} className="rounded-md border border-border bg-surface">
      <h2 id={headingId} className="px-4 pt-3 pb-2 text-lg font-semibold">
        {t("forecast.title")}
      </h2>
      {state.status === "loading" && (
        <p role="status" className="flex items-center gap-2 px-4 pb-3 font-medium">
          <LoadingIcon className="size-4" />
          {t("forecast.loading")}
        </p>
      )}
      {/* Una generación nueva monta filas nuevas, todas plegadas (FR-018a, research R7). */}
      {state.status === "loaded" && (
        <ul key={state.generation} className="divide-y divide-border border-t border-border">
          {state.forecast.days.map((day, index) => (
            <li key={day.date}>
              <ForecastDayRow day={day} index={index} />
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
