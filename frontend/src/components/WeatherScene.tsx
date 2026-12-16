"use client";

import { ConditionIcon } from "@/components/ConditionIcon";
import { CurrentWeatherCard } from "@/components/CurrentWeatherCard";
import { illustrations, Neutral } from "@/components/illustrations";
import { t } from "@/i18n/t";
import type { FailureKind } from "@/lib/api-error";
import type { components } from "@/lib/api-types";
import { type ConditionVariant, sceneVariables, variantOf, type WeatherView } from "@/lib/weather-presentation";

type City = components["schemas"]["City"];
type CurrentWeather = components["schemas"]["CurrentWeather"];

/** El mismo estado que la página (001/002); con error, además, de qué clase (005, FR-014). */
export type SceneView =
  | { status: "idle" }
  | { status: "loading"; city: City; distance?: number }
  | { status: "error"; kind?: FailureKind; city: City; distance?: number }
  | { status: "loaded"; city: City; distance?: number; weather: CurrentWeather };

interface Props {
  view: SceneView;
  onRefresh: () => void;
}

function weatherView(view: SceneView): WeatherView {
  return view.status === "loaded" ? { status: "loaded", weather: view.weather } : { status: view.status };
}

/**
 * Escena del clima (003, US1): cielo con la ilustración, condición, ciudad y, sobre el "suelo",
 * los datos de 001. Es neutral antes de elegir ciudad, al cargar, con error o sin condición
 * (FR-008, FR-011, FR-012) y se atenúa con datos desactualizados (FR-010). Ningún texto se dibuja
 * encima de la ilustración (research R6).
 */
export function WeatherScene({ view, onRefresh }: Props) {
  const variant = variantOf(weatherView(view));
  const stale = view.status === "loaded" && view.weather.stale;
  const attributes = {
    "data-condition": variant.kind === "neutral" ? "none" : variant.condition,
    "data-daylight": variant.kind === "neutral" ? "none" : variant.daylight,
    "data-stale": String(stale),
    // La escena neutral no escribe `style` (005, US4): su clase da los mismos valores desde `globals.css`.
    style: sceneVariables(variant, stale),
    // Clases completas y separadas: Tailwind las detecta en el código fuente como texto, y `text-(--ink)${...}`
    // pegado a una interpolación no se reconoce y la tinta de la escena se perdería.
    className:
      variant.kind === "neutral"
        ? "scene-neutral bg-linear-to-b from-(--sky-from) to-(--sky-to) text-(--ink)"
        : "bg-linear-to-b from-(--sky-from) to-(--sky-to) text-(--ink)",
  };
  const sky = (
    <div key={variant.kind === "neutral" ? "neutral" : `${variant.condition}-${variant.daylight}`} className="motion-safe:animate-fade-in">
      <Illustration variant={variant} animated={!stale} />
    </div>
  );

  if (view.status === "idle") return <div {...attributes}>{sky}</div>;

  return (
    <section aria-labelledby="weather-city" {...attributes}>
      {sky}
      <CurrentWeatherCard
        city={view.city}
        status={view.status}
        weather={view.status === "loaded" ? view.weather : undefined}
        errorKind={view.status === "error" ? view.kind : undefined}
        distance={view.distance}
        onRefresh={onRefresh}
        lead={view.status === "loaded" ? <ConditionHeading variant={variant} /> : undefined}
      />
    </section>
  );
}

function Illustration({ variant, animated }: { variant: ConditionVariant; animated: boolean }) {
  if (variant.kind === "neutral") return <Neutral />;
  const Scene = illustrations[variant.condition];
  return <Scene daylight={variant.daylight} animated={animated} />;
}

/** Nombre de la condición (el titular de la escena), día/noche e icono; "-" si no hay condición. */
function ConditionHeading({ variant }: { variant: ConditionVariant }) {
  if (variant.kind === "neutral") {
    return (
      <p data-testid="condition-name" className="text-[2.4375rem] leading-tight font-bold tracking-[-0.02em]">
        {t("weather.missing")}
      </p>
    );
  }
  return (
    <div className="flex items-start gap-3">
      <ConditionIcon condition={variant.condition} daylight={variant.daylight} className="mt-1.5 size-9 shrink-0" />
      <div>
        <p data-testid="condition-name" className="text-[2.4375rem] leading-tight font-bold tracking-[-0.02em] break-words">
          {t(`condition.${variant.condition}`)}
        </p>
        <p className="text-base">{t(`daylight.${variant.daylight}`)}</p>
      </div>
    </div>
  );
}
