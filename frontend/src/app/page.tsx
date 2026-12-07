"use client";

import { useRef, useState } from "react";
import { CitySearch } from "@/components/CitySearch";
import { DailyForecast, type DailyForecastView } from "@/components/DailyForecast";
import { ErrorMessage } from "@/components/ErrorMessage";
import { LocateButton } from "@/components/LocateButton";
import { LocationMessage } from "@/components/LocationMessage";
import { WeatherScene } from "@/components/WeatherScene";
import { t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import { type LocateError, locate } from "@/lib/geolocation";
import { useLatestRequest } from "@/lib/use-latest-request";

type City = components["schemas"]["City"];
type CurrentWeather = components["schemas"]["CurrentWeather"];
type NearestCity = components["schemas"]["NearestCity"];
type Forecast = components["schemas"]["DailyForecast"];

/** `distance` solo existe si la ciudad se identificó por ubicación (002, FR-011a). */
type WeatherState =
  | { status: "idle" }
  | { status: "loading"; city: City; distance?: number }
  | { status: "loaded"; city: City; distance?: number; weather: CurrentWeather }
  | { status: "error"; city: City; distance?: number };

/**
 * Pronóstico diario (004, data-model.md "ForecastState"): independiente del clima actual, con su
 * propia petición, para que el fallo o la demora de uno no afecte al otro (FR-019). `generation`
 * aumenta con cada pronóstico recibido.
 */
type ForecastState = { status: "idle" } | ({ city: City } & DailyForecastView);

/** Detección de la ubicación (002, data-model.md). */
type LocationState =
  | { status: "idle" }
  | { status: "locating" }
  | { status: "resolving" }
  | { status: "denied" }
  | { status: "unavailable" }
  | { status: "noCity" }
  | { status: "error" };

/** Respuesta no 2xx de /api/nearest-city. */
class NearestCityError extends Error {
  constructor(readonly status: number) {
    super(String(status));
  }
}

const isLocateError = (error: unknown): error is LocateError => error === "denied" || error === "unavailable";

async function fetchNearestCity(location: components["schemas"]["UserLocation"]): Promise<NearestCity> {
  // POST: la ubicación viaja en el cuerpo, nunca en la URL (FR-020).
  const response = await fetch("/api/nearest-city", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(location),
  });
  if (!response.ok) throw new NearestCityError(response.status);
  return (await response.json()) as NearestCity;
}

/**
 * Pantalla única. La ciudad elegida solo vive en memoria: nada se guarda en el navegador
 * (FR-026, y en 002 FR-019). El clima se pide con sus coordenadas al elegirla, al identificarla
 * por ubicación y al pulsar "Actualizar".
 */
export default function Home() {
  const [state, setState] = useState<WeatherState>({ status: "idle" });
  const [location, setLocation] = useState<LocationState>({ status: "idle" });
  /** Generación de la detección en curso: si cambia, su resultado se descarta (FR-006). */
  const locationRun = useRef(0);
  const { run, cancel } = useLatestRequest();
  const [forecast, setForecast] = useState<ForecastState>({ status: "idle" });
  const forecastRequest = useLatestRequest();
  const forecastGeneration = useRef(0);

  /** El usuario escribe o elige una ciudad: prevalece sobre una detección pendiente (FR-006). */
  function discardLocation() {
    locationRun.current += 1;
    setLocation({ status: "idle" });
  }

  function selectCity(city: City) {
    discardLocation();
    loadCity(city);
  }

  /** Clima actual y pronóstico de la ciudad, en paralelo (004, research R9). */
  function loadCity(city: City, distance?: number) {
    loadWeather(city, distance);
    loadForecast(city);
  }

  async function locateUser() {
    const generation = ++locationRun.current;
    const current = () => locationRun.current === generation;
    setLocation({ status: "locating" });
    try {
      const userLocation = await locate();
      if (!current()) return;
      setLocation({ status: "resolving" });
      const nearest = await fetchNearestCity(userLocation);
      if (!current()) return;
      setLocation({ status: "idle" });
      loadCity(nearest.city, nearest.distance);
    } catch (error) {
      if (!current()) return;
      // Sin ciudad no se muestra clima (FR-011b, FR-012 a FR-014). 404 = ninguna ciudad a 300 km o
      // menos; cualquier otro fallo, incluido uno de red, es "Error interno". Todos se reintentan
      // pulsando de nuevo y se borran al escribir (FR-016, FR-017).
      // El pronóstico solo se muestra con la ficha: desaparece con ella (004, FR-017a).
      cancel();
      setState({ status: "idle" });
      forecastRequest.cancel();
      setForecast({ status: "idle" });
      if (isLocateError(error)) setLocation({ status: error });
      else if (error instanceof NearestCityError && error.status === 404) setLocation({ status: "noCity" });
      else setLocation({ status: "error" });
    }
  }

  function loadWeather(city: City, distance?: number) {
    // Pasa a "cargando" sin datos anteriores: nunca se muestran los de otra ciudad (Edge Cases).
    setState({ status: "loading", city, distance });
    const params = new URLSearchParams({ latitude: String(city.latitude), longitude: String(city.longitude) });
    run(
      async (signal) => {
        const response = await fetch(`/api/current-weather?${params.toString()}`, { signal });
        if (!response.ok) throw new Error(String(response.status));
        return (await response.json()) as CurrentWeather;
      },
      (weather) => setState({ status: "loaded", city, distance, weather }),
      () => setState({ status: "error", city, distance }),
    );
  }

  /** Siempre con las coordenadas de la ciudad, nunca con la ubicación del usuario (004, FR-032). */
  function loadForecast(city: City) {
    // Pasa a "cargando" sin datos anteriores (FR-017, FR-018a).
    setForecast({ status: "loading", city });
    const params = new URLSearchParams({ latitude: String(city.latitude), longitude: String(city.longitude) });
    forecastRequest.run(
      async (signal) => {
        const response = await fetch(`/api/daily-forecast?${params.toString()}`, { signal });
        if (!response.ok) throw new Error(String(response.status));
        return (await response.json()) as Forecast;
      },
      (days) => {
        forecastGeneration.current += 1;
        setForecast({ status: "loaded", city, forecast: days, generation: forecastGeneration.current });
      },
      () => setForecast({ status: "error", city }),
    );
  }

  return (
    <>
      {/* Columna única de 36 rem como máximo, alineada a la izquierda (003, research R13). La
          cabecera (hito "banner") lleva el nombre de la aplicación y "Usar mi ubicación"
          (criterio 1 de US2). */}
      <header className="mx-auto flex w-full max-w-xl flex-col gap-5 px-4 pt-6">
        <h1 className="text-[1.5625rem] leading-none font-bold tracking-[-0.02em]">{t("app.title")}</h1>
        <LocateButton
          busy={location.status === "locating" || location.status === "resolving"}
          onLocate={() => void locateUser()}
        />
      </header>
      <main className="mx-auto flex w-full max-w-xl flex-1 flex-col gap-5 px-4 pt-5">
        {(location.status === "denied" || location.status === "unavailable" || location.status === "noCity") && (
          <LocationMessage kind={location.status} />
        )}
        {location.status === "error" && <ErrorMessage />}
        <CitySearch onSelect={selectCity} onTextChange={discardLocation} />
        {/* La escena es neutral sin ciudad, al cargar y con error (003). "Actualizar" refresca la
            misma ciudad sin volver a detectar la ubicación (002, FR-010). */}
        <div className="-mx-4 mt-1">
          <WeatherScene
            view={state}
            onRefresh={() => {
              if (state.status !== "idle") loadCity(state.city, state.distance);
            }}
          />
        </div>
        {/* Debajo de la escena, sobre el fondo del tema, y solo con la ficha (004, FR-009, FR-017a). */}
        {state.status !== "idle" && forecast.status !== "idle" && (
          // "Reintentar" pide solo el pronóstico de la misma ciudad; el clima no cambia (FR-021).
          <DailyForecast state={forecast} onRetry={() => loadForecast(forecast.city)} />
        )}
      </main>
      {/* Fuera de la escena, sobre el fondo del tema (FR-019). */}
      <footer className="mx-auto w-full max-w-xl px-4 pt-3 pb-5 text-sm text-muted">
        {/* Atribución exigida por las licencias de Open-Meteo (CC BY 4.0) y GeoNames. */}
        <p>
          {t("attribution.weather")}{" "}
          <a href="https://open-meteo.com/" className="inline-flex min-h-11 min-w-11 items-center text-ink underline underline-offset-2">
            {t("attribution.weatherSource")}
          </a>
        </p>
        <p>
          {t("attribution.locations")}{" "}
          <a href="https://www.geonames.org/" className="inline-flex min-h-11 min-w-11 items-center text-ink underline underline-offset-2">
            {t("attribution.locationsSource")}
          </a>
        </p>
      </footer>
    </>
  );
}
