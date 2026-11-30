"use client";

import { useRef, useState } from "react";
import { CitySearch } from "@/components/CitySearch";
import { CurrentWeatherCard } from "@/components/CurrentWeatherCard";
import { ErrorMessage } from "@/components/ErrorMessage";
import { LocateButton } from "@/components/LocateButton";
import { LocationMessage } from "@/components/LocationMessage";
import { t } from "@/i18n/t";
import type { components } from "@/lib/api-types";
import { type LocateError, locate } from "@/lib/geolocation";
import { useLatestRequest } from "@/lib/use-latest-request";

type City = components["schemas"]["City"];
type CurrentWeather = components["schemas"]["CurrentWeather"];
type NearestCity = components["schemas"]["NearestCity"];

/** `distance` solo existe si la ciudad se identificó por ubicación (002, FR-011a). */
type WeatherState =
  | { status: "idle" }
  | { status: "loading"; city: City; distance?: number }
  | { status: "loaded"; city: City; distance?: number; weather: CurrentWeather }
  | { status: "error"; city: City; distance?: number };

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

  /** El usuario escribe o elige una ciudad: prevalece sobre una detección pendiente (FR-006). */
  function discardLocation() {
    locationRun.current += 1;
    setLocation({ status: "idle" });
  }

  function selectCity(city: City) {
    discardLocation();
    loadWeather(city);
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
      loadWeather(nearest.city, nearest.distance);
    } catch (error) {
      if (!current()) return;
      // Sin ciudad no se muestra clima (FR-011b, FR-012 a FR-014). 404 = ninguna ciudad a 300 km o
      // menos; cualquier otro fallo, incluido uno de red, es "Error interno". Todos se reintentan
      // pulsando de nuevo y se borran al escribir (FR-016, FR-017).
      cancel();
      setState({ status: "idle" });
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

  return (
    <>
      <main className="mx-auto flex w-full max-w-xl flex-1 flex-col gap-6 px-4 py-6">
        <h1 className="text-2xl font-semibold">{t("app.title")}</h1>
        <LocateButton
          busy={location.status === "locating" || location.status === "resolving"}
          onLocate={() => void locateUser()}
        />
        {(location.status === "denied" || location.status === "unavailable" || location.status === "noCity") && (
          <LocationMessage kind={location.status} />
        )}
        {location.status === "error" && <ErrorMessage />}
        <CitySearch onSelect={selectCity} onTextChange={discardLocation} />
        {/* "Actualizar" refresca la misma ciudad sin volver a detectar la ubicación (FR-010). */}
        {state.status === "loading" && (
          <CurrentWeatherCard
            city={state.city}
            status="loading"
            distance={state.distance}
            onRefresh={() => loadWeather(state.city, state.distance)}
          />
        )}
        {state.status === "error" && (
          <CurrentWeatherCard
            city={state.city}
            status="error"
            distance={state.distance}
            onRefresh={() => loadWeather(state.city, state.distance)}
          />
        )}
        {state.status === "loaded" && (
          <CurrentWeatherCard
            city={state.city}
            status="loaded"
            weather={state.weather}
            distance={state.distance}
            onRefresh={() => loadWeather(state.city, state.distance)}
          />
        )}
      </main>
      <footer className="mx-auto w-full max-w-xl border-t border-neutral-200 px-4 pt-2 pb-4 text-sm text-neutral-600 dark:border-neutral-800 dark:text-neutral-400">
        {/* Atribución exigida por las licencias de Open-Meteo (CC BY 4.0) y GeoNames. */}
        <p>
          {t("attribution.weather")}{" "}
          <a href="https://open-meteo.com/" className="inline-flex min-h-11 min-w-11 items-center underline">
            {t("attribution.weatherSource")}
          </a>
        </p>
        <p>
          {t("attribution.locations")}{" "}
          <a href="https://www.geonames.org/" className="inline-flex min-h-11 min-w-11 items-center underline">
            {t("attribution.locationsSource")}
          </a>
        </p>
      </footer>
    </>
  );
}
