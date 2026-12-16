import { useId } from "react";
import { ErrorMessage } from "@/components/ErrorMessage";
import { ForecastDayRow } from "@/components/ForecastDayRow";
import { ErrorIcon, LoadingIcon, RefreshIcon } from "@/components/icons";
import { t } from "@/i18n/t";
import type { FailureKind } from "@/lib/api-error";
import type { components } from "@/lib/api-types";

type Forecast = components["schemas"]["DailyForecast"];

/** Estado de la sección (data-model.md, "ForecastState"), sin la ciudad, que ya muestra la ficha. */
export type DailyForecastView =
  | { status: "loading" }
  | { status: "loaded"; forecast: Forecast; generation: number }
  | { status: "error"; kind?: FailureKind };

interface Props {
  state: DailyForecastView;
  /** Vuelve a pedir solo el pronóstico de la misma ciudad (FR-021). */
  onRetry: () => void;
}

/**
 * "Próximos días" (004, FR-009): una tarjeta debajo de la escena, sobre el fondo del tema (research
 * R6), con una fila por día en orden cronológico. Mientras carga no muestra ningún dato anterior
 * (FR-017, FR-018a). Si falla, muestra su propio mensaje y "Reintentar" sin afectar al clima
 * actual (US3, FR-020, FR-021): nunca "Error interno", que es el mensaje del clima (FR-022a). Con el
 * servicio saturado, el aviso de 005 ocupa su lugar (FR-014).
 */
export function DailyForecast({ state, onRetry }: Props) {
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
      {state.status === "error" && (
        <div className="flex flex-col gap-3 px-4 pb-4">
          {state.kind === "busy" ? (
            <ErrorMessage kind="busy" />
          ) : (
            <p role="alert" className="flex items-center gap-2 text-sm font-semibold text-error">
              <ErrorIcon />
              {t("forecast.error")}
            </p>
          )}
          {/* El mismo estilo que "Actualizar" de la ficha (003). */}
          <button
            type="button"
            onClick={onRetry}
            className="inline-flex min-h-11 min-w-11 w-full items-center justify-center gap-2 rounded-md border-2 border-current px-4 font-semibold hover:bg-current/10"
          >
            <RefreshIcon />
            {t("forecast.retry")}
          </button>
        </div>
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
