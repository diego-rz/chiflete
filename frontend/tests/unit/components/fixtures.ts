import type { components } from "@/lib/api-types";

export type City = components["schemas"]["City"];
export type CitySearchPage = components["schemas"]["CitySearchPage"];
export type CurrentWeather = components["schemas"]["CurrentWeather"];
export type DailyForecast = components["schemas"]["DailyForecast"];

export const cordoba = {
  id: 3860259,
  name: "Córdoba",
  province: "Provincia de Córdoba",
  country: "Argentina",
  latitude: -31.4135,
  longitude: -64.18105,
} satisfies City;

export const sanJuan = {
  id: 4568127,
  name: "San Juan",
  country: "Puerto Rico",
  latitude: 18.46633,
  longitude: -66.10572,
} satisfies City;

export const weather = {
  measurementSystem: "METRIC",
  observedAt: "2026-11-01T02:00:00Z",
  stale: false,
  temperature: 20.8,
  precipitation: 0,
  windSpeed: 3.6,
  windDirection: 198,
  relativeHumidity: 69,
  pressure: 1010.9,
  visibility: 49.26,
} satisfies CurrentWeather;

/** Pronóstico de Córdoba (004): el ejemplo del contrato y un día con datos ausentes. */
export const forecast = {
  measurementSystem: "METRIC",
  days: [
    { date: "2026-12-04", condition: "CLOUDY", temperatureMax: 24.8, temperatureMin: 14.8, precipitationProbability: 0, windSpeedMax: 18, windDirection: 32, uvIndex: 9, sunrise: "06:04", sunset: "20:09" },
    { date: "2026-12-05", condition: "PARTLY_CLOUDY", temperatureMax: 26.5, temperatureMin: 16.5, precipitationProbability: 11, windSpeedMax: 19.9, windDirection: 32, uvIndex: 9, sunrise: "06:04", sunset: "20:10" },
    { date: "2026-12-06", condition: "RAIN", temperatureMax: 31, temperatureMin: 16.7, precipitationProbability: 76, windSpeedMax: 16.2, windDirection: 53, uvIndex: 10, sunrise: "06:04", sunset: "20:11" },
    { date: "2026-12-07" },
    { date: "2026-12-08", condition: "SNOW", temperatureMax: -0.9, temperatureMin: -10.2, precipitationProbability: 84, windSpeedMax: 7.6, windDirection: 142, uvIndex: 0 },
    { date: "2026-12-09", condition: "THUNDERSTORM", temperatureMax: 27.3, temperatureMin: 18.6, precipitationProbability: 69, windSpeedMax: 11.6, windDirection: 205, uvIndex: 10, sunrise: "06:04", sunset: "20:13" },
    { date: "2026-12-10", condition: "CLEAR", temperatureMax: 28.2, temperatureMin: 17.3, precipitationProbability: 38, windSpeedMax: 10.6, windDirection: 177, uvIndex: 4, sunrise: "06:05", sunset: "20:14" },
  ],
} satisfies DailyForecast;

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
}
