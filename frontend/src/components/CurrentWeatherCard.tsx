"use client";

import type { ReactNode } from "react";
import { cityRegion } from "@/components/CityResultList";
import { ErrorMessage } from "@/components/ErrorMessage";
import { LoadingIcon, RefreshIcon } from "@/components/icons";
import { StaleWarning } from "@/components/StaleWarning";
import { type MessageKey, t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import type { FailureKind } from "@/lib/api-error";
import { formatDistance, formatNumber, formatObservedAt, toCardinal } from "@/lib/format";

type City = components["schemas"]["City"];
type CurrentWeather = components["schemas"]["CurrentWeather"];

interface Props {
  city: City;
  status: "loading" | "loaded" | "error";
  weather?: CurrentWeather;
  /** Con `status="error"`: por saturación del servicio o por otro fallo (005, FR-014). */
  errorKind?: FailureKind;
  /** Km hasta la ubicación del usuario, solo si la ciudad se identificó por ubicación (002, FR-011a). */
  distance?: number;
  onRefresh: () => void;
  /** Titular de la condición que la escena pone antes de la temperatura (003, FR-006). */
  lead?: ReactNode;
}

/** Valor con su unidad, o "-" si el proveedor no lo informa; 0 se muestra como 0 (FR-018). */
function measure(value: number | undefined, unit: MessageKey): string {
  return value === undefined ? t("weather.missing") : `${formatNumber(value)} ${t(unit)}`;
}

/** Los datos que van sobre el "suelo"; la temperatura va grande en el cielo (003). */
function rows(weather: CurrentWeather): { label: MessageKey; value: string }[] {
  return [
    { label: "weather.precipitation", value: measure(weather.precipitation, "unit.millimeters") },
    { label: "weather.windSpeed", value: measure(weather.windSpeed, "unit.kmh") },
    {
      label: "weather.windDirection",
      value: weather.windDirection === undefined ? t("weather.missing") : t(toCardinal(weather.windDirection)),
    },
    { label: "weather.relativeHumidity", value: measure(weather.relativeHumidity, "unit.percent") },
    { label: "weather.pressure", value: measure(weather.pressure, "unit.hpa") },
    { label: "weather.visibility", value: measure(weather.visibility, "unit.kilometers") },
  ];
}

/**
 * Clima actual de la ciudad elegida (FR-012 a FR-019), dentro de la escena de 003: arriba, sobre
 * el cielo, la condición, la temperatura y la ciudad; tras el horizonte, sobre el "suelo", los
 * demás datos, la hora y "Actualizar". La hora se formatea en el navegador, con la zona horaria
 * del dispositivo (FR-017). Si falla el proveedor, "Error interno" (o el aviso de servicio saturado,
 * 005) sustituye a los datos y "Actualizar" permite reintentar (FR-022, FR-024).
 */
export function CurrentWeatherCard({ city, status, weather, errorKind, distance, onRefresh, lead }: Props) {
  const region = cityRegion(city);
  const loaded = status === "loaded" && weather !== undefined;
  return (
    <div>
      <div className="flex flex-col gap-1 px-4 pb-4">
        {loaded && weather.stale && <StaleWarning />}
        {loaded && lead}
        {loaded && (
          <p className="text-[1.9375rem] leading-tight font-semibold tabular-nums">
            <span className="sr-only">{t("weather.temperature")} </span>
            <span>{measure(weather.temperature, "unit.celsius")}</span>
          </p>
        )}
        <h2 id="weather-city" className="mt-2 text-xl font-semibold break-words">
          {city.name}
        </h2>
        {region !== "" && <p className="text-sm break-words">{region}</p>}
        {distance !== undefined && <p className="text-sm">{formatDistance(distance)}</p>}
        {status === "loading" && (
          <p role="status" className="mt-3 flex items-center gap-2 font-medium">
            <LoadingIcon className="size-4" />
            {t("weather.loading")}
          </p>
        )}
        {status === "error" && <ErrorMessage kind={errorKind} className="mt-3" />}
      </div>

      <Horizon />
      <div className="flex flex-col gap-4 bg-(--ground) px-4 pt-2 pb-5">
        {loaded && (
          <dl className="grid grid-cols-2 gap-x-4 gap-y-2 sm:grid-cols-4">
            {rows(weather).map(({ label, value }) => (
              <div key={label} className="flex flex-col">
                <dt className="text-sm">{t(label)}</dt>
                <dd className="font-semibold tabular-nums">{value}</dd>
              </div>
            ))}
            {weather.observedAt !== undefined && (
              <div className="col-span-2 flex flex-col">
                <dt className="text-sm">{t("weather.observedAt")}</dt>
                <dd className="font-semibold tabular-nums">{formatObservedAt(weather.observedAt)}</dd>
              </div>
            )}
          </dl>
        )}
        {status !== "loading" && <RefreshButton onClick={onRefresh} />}
      </div>
    </div>
  );
}

/** Línea de lomas entre el cielo y el suelo: el único trazo del paisaje que no se mueve. */
function Horizon() {
  return (
    <svg aria-hidden="true" focusable="false" viewBox="0 0 320 24" preserveAspectRatio="none" className="block h-6 w-full">
      <path d="M0 24V15c38-9 74-11 112-5s72 9 112 1 64-11 96-6v19z" fill="var(--ground)" />
    </svg>
  );
}

function RefreshButton({ onClick }: { onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="inline-flex min-h-11 min-w-11 w-full items-center justify-center gap-2 rounded-md border-2 border-current px-4 font-semibold hover:bg-current/10"
    >
      <RefreshIcon />
      {t("weather.refresh")}
    </button>
  );
}
