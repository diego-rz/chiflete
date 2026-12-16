/**
 * Backend simulado para las pruebas E2E. Responde como el backend real según
 * contract/openapi.yaml. Las respuestas se tipan con los tipos generados del contrato
 * (`satisfies`), así que `tsc` falla si dejan de cumplirlo (Principio I).
 *
 * Se ejecuta con Node 24 sin compilar: `node tests/e2e/mock-backend.mts <puerto>`.
 */
import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import type { components } from "../../src/lib/api-types";

type City = components["schemas"]["City"];
type CitySearchPage = components["schemas"]["CitySearchPage"];
type CurrentWeather = components["schemas"]["CurrentWeather"];
type WeatherCondition = components["schemas"]["WeatherCondition"];
type NearestCity = components["schemas"]["NearestCity"];
type UserLocation = components["schemas"]["UserLocation"];
type ErrorBody = components["schemas"]["Error"];
type DailyForecast = components["schemas"]["DailyForecast"];
type ForecastDay = components["schemas"]["ForecastDay"];

const cities = [
  { id: 3860259, name: "Córdoba", province: "Provincia de Córdoba", country: "Argentina", latitude: -31.4135, longitude: -64.18105 },
  { id: 2519240, name: "Córdoba", province: "Andalucía", country: "España", latitude: 37.89155, longitude: -4.77275 },
  { id: 3530240, name: "Córdoba", province: "Veracruz", country: "México", latitude: 18.88415, longitude: -96.92587 },
  { id: 3685533, name: "Córdoba", province: "Departamento de Córdoba", country: "Colombia", latitude: 8.33333, longitude: -75.66667 },
  { id: 3465328, name: "Cordobá", province: "Paraná", country: "Brasil", latitude: -25.6, longitude: -50.5 },
  { id: 3860260, name: "Cordobita", country: "Argentina", latitude: -30.1, longitude: -64.5 },
  { id: 3838583, name: "Rosario", province: "Provincia de Santa Fe", country: "Argentina", latitude: -32.94682, longitude: -60.63932 },
  // 12 ciudades que empiezan por "San" para "Ver más resultados" (5, 10 y 12).
  { id: 3837213, name: "San Juan", province: "Provincia de San Juan", country: "Argentina", latitude: -31.5375, longitude: -68.53639 },
  { id: 4568127, name: "San Juan", country: "Puerto Rico", latitude: 18.46633, longitude: -66.10572 },
  { id: 3621849, name: "San José", province: "Provincia de San José", country: "Costa Rica", latitude: 9.93333, longitude: -84.08333 },
  { id: 5392171, name: "San José", province: "California", country: "Estados Unidos", latitude: 37.33939, longitude: -121.89496 },
  { id: 3583361, name: "San Salvador", province: "Departamento de San Salvador", country: "El Salvador", latitude: 13.68935, longitude: -89.18718 },
  { id: 3871336, name: "Santiago", province: "Región Metropolitana de Santiago", country: "Chile", latitude: -33.45694, longitude: -70.64827 },
  { id: 3492908, name: "Santo Domingo", province: "Distrito Nacional", country: "República Dominicana", latitude: 18.47186, longitude: -69.89232 },
  { id: 3836277, name: "Santa Fe", province: "Provincia de Santa Fe", country: "Argentina", latitude: -31.64881, longitude: -60.70868 },
  { id: 3836564, name: "San Miguel de Tucumán", province: "Provincia de Tucumán", country: "Argentina", latitude: -26.82414, longitude: -65.2226 },
  { id: 3837702, name: "San Fernando del Valle de Catamarca", province: "Provincia de Catamarca", country: "Argentina", latitude: -28.46957, longitude: -65.78524 },
  { id: 3109718, name: "San Sebastián", province: "País Vasco", country: "España", latitude: 43.31283, longitude: -1.97499 },
  { id: 3450554, name: "Santa Maria", province: "Rio Grande do Sul", country: "Brasil", latitude: -29.68417, longitude: -53.80694 },
  // Casos de US3: datos parciales y observación desactualizada.
  { id: 3833367, name: "Ushuaia", province: "Tierra del Fuego", country: "Argentina", latitude: -54.8, longitude: -68.3 },
  { id: 6255152, name: "Vostok", country: "Antártida", latitude: -78.46, longitude: 106.84 },
  // 003: ciudades con cada condición (ninguna empieza por "San" ni "Cor").
  { id: 3844421, name: "Mendoza", province: "Provincia de Mendoza", country: "Argentina", latitude: -32.89084, longitude: -68.82717 },
  { id: 3838233, name: "Salta", province: "Provincia de Salta", country: "Argentina", latitude: -24.7859, longitude: -65.41166 },
  { id: 3843123, name: "Neuquén", province: "Provincia del Neuquén", country: "Argentina", latitude: -38.95161, longitude: -68.0591 },
  { id: 3936456, name: "Lima", province: "Lima", country: "Perú", latitude: -12.04318, longitude: -77.02824 },
  { id: 3432043, name: "La Plata", province: "Provincia de Buenos Aires", country: "Argentina", latitude: -34.92145, longitude: -57.95453 },
  { id: 3429886, name: "Posadas", province: "Provincia de Misiones", country: "Argentina", latitude: -27.36708, longitude: -55.89608 },
  // 004: pronóstico diario (ninguna empieza por "San" ni "Cor", para no alterar las cuentas de 001).
  { id: 1850147, name: "Tokio", province: "Tokio", country: "Japón", latitude: 35.6895, longitude: 139.69171 },
  { id: 2729907, name: "Longyearbyen", province: "Svalbard", country: "Noruega", latitude: 78.22, longitude: 15.65 },
  { id: 3833883, name: "Trelew", province: "Provincia del Chubut", country: "Argentina", latitude: -43.24895, longitude: -65.30505 },
  // 004: errores independientes (quickstart §2). Paraná: falla el pronóstico; Resistencia: falla el
  // clima actual; Formosa: fallan los dos.
  { id: 3841956, name: "Paraná", province: "Provincia de Entre Ríos", country: "Argentina", latitude: -31.73197, longitude: -60.5238 },
  { id: 3839307, name: "Resistencia", province: "Provincia del Chaco", country: "Argentina", latitude: -27.46056, longitude: -58.98389 },
  { id: 3433955, name: "Formosa", province: "Provincia de Formosa", country: "Argentina", latitude: -26.17753, longitude: -58.17814 },
  // 005: saturación (service-busy.spec.ts). Ninguna la usa otra prueba y ninguna empieza por "San" ni
  // "Cor". Seis ciudades que empiezan por "Villa": la segunda tanda de esa búsqueda responde 503
  // SERVICE_BUSY (1 + 5 resultados, así que hay "Ver más resultados").
  { id: 3832234, name: "Villa Carlos Paz", province: "Provincia de Córdoba", country: "Argentina", latitude: -31.42413, longitude: -64.49778 },
  { id: 3832206, name: "Villa María", province: "Provincia de Córdoba", country: "Argentina", latitude: -32.4075, longitude: -63.24 },
  { id: 3832159, name: "Villa Mercedes", province: "Provincia de San Luis", country: "Argentina", latitude: -33.675, longitude: -65.4578 },
  { id: 3832161, name: "Villa Gesell", province: "Provincia de Buenos Aires", country: "Argentina", latitude: -37.2639, longitude: -56.973 },
  { id: 3832197, name: "Villa Allende", province: "Provincia de Córdoba", country: "Argentina", latitude: -31.2953, longitude: -64.2956 },
  { id: 3832205, name: "Villa Dolores", province: "Provincia de Córdoba", country: "Argentina", latitude: -31.9453, longitude: -65.1892 },
  // Rawson: el clima actual y el pronóstico responden 503 SERVICE_BUSY.
  { id: 3839637, name: "Rawson", province: "Provincia del Chubut", country: "Argentina", latitude: -43.30016, longitude: -65.10228 },
  // Puerto Madryn: solo el pronóstico responde 503 SERVICE_BUSY.
  { id: 3840300, name: "Puerto Madryn", province: "Provincia del Chubut", country: "Argentina", latitude: -42.76921, longitude: -65.03851 },
  // Zapala: el clima actual tarda, y el backend simulado anota si el cliente abandona.
  { id: 3832899, name: "Zapala", province: "Provincia del Neuquén", country: "Argentina", latitude: -38.89905, longitude: -70.05437 },
  // Nombres largos para comprobar que se ajustan a 320 px sin scroll horizontal.
  {
    id: 2644418,
    name: "Llanfairpwllgwyngyllgogerychwyrndrobwllllantysiliogogogoch",
    province: "Isle of Anglesey County Council Administrative Area",
    country: "Reino Unido de Gran Bretaña e Irlanda del Norte",
    latitude: 53.22,
    longitude: -4.2,
  },
] satisfies City[];

const weatherByCityId = new Map<number, CurrentWeather>([
  [
    3860259,
    {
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
      condition: "CLEAR",
      isDay: false,
    } satisfies CurrentWeather,
  ],
  [
    3838583,
    {
      measurementSystem: "METRIC",
      observedAt: "2026-11-01T02:00:00Z",
      stale: false,
      temperature: 17.3,
      precipitation: 1.2,
      windSpeed: 12.4,
      windDirection: 90,
      relativeHumidity: 81,
      pressure: 1005.2,
      visibility: 12,
      condition: "RAIN",
      isDay: false,
    } satisfies CurrentWeather,
  ],
  [
    3833367,
    {
      measurementSystem: "METRIC",
      observedAt: "2026-11-01T02:00:00Z",
      stale: false,
      temperature: 4.2,
      precipitation: 0,
      windSpeed: 0,
      relativeHumidity: 77,
      pressure: 998.1,
    } satisfies CurrentWeather,
  ],
  [
    6255152,
    {
      measurementSystem: "METRIC",
      observedAt: "2026-10-31T18:00:00Z",
      stale: true,
      temperature: -52.3,
      precipitation: 0,
      windSpeed: 14.8,
      windDirection: 270,
      relativeHumidity: 60,
      pressure: 1002.4,
      visibility: 10,
      condition: "SNOW",
      isDay: true,
    } satisfies CurrentWeather,
  ],
  // 003: una ciudad por condición (Ushuaia queda sin condición y Salta sin isDay).
  [3844421, conditionWeather("CLEAR", true)],
  [3838233, conditionWeather("PARTLY_CLOUDY")],
  [3843123, conditionWeather("CLOUDY", true)],
  [3936456, conditionWeather("FOG", true)],
  [3432043, conditionWeather("DRIZZLE", true)],
  [3429886, conditionWeather("THUNDERSTORM", false)],
  // 004: clima actual normal para las ciudades del pronóstico.
  [1850147, conditionWeather("CLOUDY", false)],
  [2729907, conditionWeather("SNOW", false)],
  [3833883, conditionWeather("CLEAR", true)],
  [3841956, conditionWeather("PARTLY_CLOUDY", true)],
]);

/** 004: ciudades cuyo clima actual o cuyo pronóstico responden 502 (quickstart §2). */
const currentWeatherDown = new Set([3839307, 3433955]);
const dailyForecastDown = new Set([3841956, 3433955]);

/**
 * 005 (service-busy.spec.ts): el backend real responde 503 SERVICE_BUSY cuando un proveedor está
 * saturado (FR-009). Rawson: clima actual y pronóstico. Puerto Madryn: solo el pronóstico.
 */
const serviceBusy = { code: "SERVICE_BUSY" } satisfies ErrorBody;
const currentWeatherBusy = new Set([3839637]);
const dailyForecastBusy = new Set([3839637, 3840300]);
/** Ciudades cuyo clima actual tarda en responder, para comprobar que el cliente cancela (FR-011). */
const currentWeatherSlow = new Set([3832899]);
weatherByCityId.set(3840300, conditionWeather("CLEAR", true));

/**
 * Lo que recibió este backend simulado, para las pruebas que miran lo que NO debe pasar (FR-016) o
 * lo que debe cortarse (FR-011). Se consulta con `GET /__stats`. Las claves llevan el método, la
 * ruta y la consulta, o la ubicación del cuerpo en `POST /api/v1/nearest-city`; las pruebas usan
 * ciudades y textos que ninguna otra usa, así que sus cuentas no se mezclan aunque corran en paralelo.
 */
const received = new Map<string, number>();
/** Peticiones lentas que el cliente cortó antes de que se respondieran. */
const cancelled = new Map<string, number>();
/** Cuánto aguanta una respuesta lenta sin que el cliente la corte (más que los 5 s del proxy). */
const SLOW_RESPONSE_MS = 8000;

function record(key: string): void {
  received.set(key, (received.get(key) ?? 0) + 1);
}

/**
 * Responde 200 pasado `SLOW_RESPONSE_MS`, salvo que el cliente corte antes: entonces lo anota en
 * `cancelled`. El corte llega cuando el proxy aborta su llamada, que cierra la conexión.
 */
function respondSlowly(res: ServerResponse, key: string, body: unknown): void {
  const timer = setTimeout(() => json(res, 200, body), SLOW_RESPONSE_MS);
  res.on("close", () => {
    clearTimeout(timer);
    if (!res.writableEnded) cancelled.set(key, (cancelled.get(key) ?? 0) + 1);
  });
}

/** Días con fechas consecutivas desde `first`; cada día añade sus datos a la fecha. */
function days(first: string, values: Omit<ForecastDay, "date">[]): ForecastDay[] {
  const start = Date.parse(`${first}T00:00:00Z`);
  return values.map((day, i) => ({ date: new Date(start + i * 86_400_000).toISOString().slice(0, 10), ...day }));
}

/**
 * Pronóstico por defecto para cualquier otra coordenada (004): fechas fijas del 4 al 10 de
 * diciembre de 2026, siete de las ocho condiciones (la tormenta está en Córdoba), valores con un
 * decimal y UV 6, 8 y 11 para cubrir los niveles que no tienen las demás ciudades.
 */
const defaultForecast = {
  measurementSystem: "METRIC",
  days: days("2026-12-04", [
    { condition: "CLEAR", temperatureMax: 27.4, temperatureMin: 13.2, precipitationProbability: 0, windSpeedMax: 12.3, windDirection: 45, uvIndex: 11, sunrise: "06:10", sunset: "20:05" },
    { condition: "PARTLY_CLOUDY", temperatureMax: 25.1, temperatureMin: 14.6, precipitationProbability: 10, windSpeedMax: 15.8, windDirection: 90, uvIndex: 8, sunrise: "06:10", sunset: "20:06" },
    { condition: "CLOUDY", temperatureMax: 22.7, temperatureMin: 15.3, precipitationProbability: 25, windSpeedMax: 18.4, windDirection: 135, uvIndex: 6, sunrise: "06:10", sunset: "20:07" },
    { condition: "FOG", temperatureMax: 19.9, temperatureMin: 12.1, precipitationProbability: 30, windSpeedMax: 5.2, windDirection: 180, uvIndex: 3, sunrise: "06:11", sunset: "20:07" },
    { condition: "DRIZZLE", temperatureMax: 18.6, temperatureMin: 11.8, precipitationProbability: 55, windSpeedMax: 9.6, windDirection: 225, uvIndex: 2, sunrise: "06:11", sunset: "20:08" },
    { condition: "RAIN", temperatureMax: 16.2, temperatureMin: 10.4, precipitationProbability: 85, windSpeedMax: 24.5, windDirection: 270, uvIndex: 1, sunrise: "06:11", sunset: "20:09" },
    { condition: "SNOW", temperatureMax: 2.3, temperatureMin: -4.7, precipitationProbability: 70, windSpeedMax: 31.1, windDirection: 315, uvIndex: 0, sunrise: "06:12", sunset: "20:09" },
  ]),
} satisfies DailyForecast;

const forecastByCityId = new Map<number, DailyForecast>([
  // Córdoba: los valores de backend/src/test/resources/openmeteo/daily-cordoba.json.
  [
    3860259,
    {
      measurementSystem: "METRIC",
      days: days("2026-12-04", [
        { condition: "CLOUDY", temperatureMax: 24.3, temperatureMin: 14.8, precipitationProbability: 0, windSpeedMax: 16.6, windDirection: 30, uvIndex: 9, sunrise: "06:04", sunset: "20:09" },
        { condition: "CLOUDY", temperatureMax: 26.6, temperatureMin: 16.7, precipitationProbability: 11, windSpeedMax: 18.6, windDirection: 29, uvIndex: 9, sunrise: "06:04", sunset: "20:10" },
        { condition: "PARTLY_CLOUDY", temperatureMax: 31, temperatureMin: 16.7, precipitationProbability: 20, windSpeedMax: 16.2, windDirection: 53, uvIndex: 10, sunrise: "06:04", sunset: "20:11" },
        { condition: "DRIZZLE", temperatureMax: 31.8, temperatureMin: 18.9, precipitationProbability: 41, windSpeedMax: 12.1, windDirection: 16, uvIndex: 10, sunrise: "06:04", sunset: "20:12" },
        { condition: "DRIZZLE", temperatureMax: 28.1, temperatureMin: 18.3, precipitationProbability: 76, windSpeedMax: 11.8, windDirection: 5, uvIndex: 9, sunrise: "06:04", sunset: "20:12" },
        { condition: "THUNDERSTORM", temperatureMax: 27.3, temperatureMin: 18.6, precipitationProbability: 69, windSpeedMax: 11.6, windDirection: 205, uvIndex: 10, sunrise: "06:04", sunset: "20:13" },
        { condition: "CLOUDY", temperatureMax: 28.2, temperatureMin: 17.3, precipitationProbability: 38, windSpeedMax: 10.6, windDirection: 177, uvIndex: 4, sunrise: "06:05", sunset: "20:14" },
      ]),
    } satisfies DailyForecast,
  ],
  // Tokio: fecha local adelantada (daily-tokyo.json): "Hoy" es el 5 de diciembre.
  [
    1850147,
    {
      measurementSystem: "METRIC",
      days: days("2026-12-05", [
        { condition: "CLOUDY", temperatureMax: 16.3, temperatureMin: 5.2, precipitationProbability: 3, windSpeedMax: 4.4, windDirection: 353, uvIndex: 3, sunrise: "06:35", sunset: "16:27" },
        { condition: "DRIZZLE", temperatureMax: 15.2, temperatureMin: 9.6, precipitationProbability: 59, windSpeedMax: 6, windDirection: 351, uvIndex: 2, sunrise: "06:36", sunset: "16:27" },
        { condition: "RAIN", temperatureMax: 12.2, temperatureMin: 10.6, precipitationProbability: 84, windSpeedMax: 7.5, windDirection: 348, uvIndex: 1, sunrise: "06:37", sunset: "16:27" },
        { condition: "DRIZZLE", temperatureMax: 15.8, temperatureMin: 10.6, precipitationProbability: 80, windSpeedMax: 9.3, windDirection: 344, uvIndex: 3, sunrise: "06:38", sunset: "16:27" },
        { condition: "RAIN", temperatureMax: 13.6, temperatureMin: 10.5, precipitationProbability: 62, windSpeedMax: 7.8, windDirection: 353, uvIndex: 0, sunrise: "06:38", sunset: "16:27" },
        { condition: "RAIN", temperatureMax: 10.5, temperatureMin: 7.3, precipitationProbability: 57, windSpeedMax: 12.9, windDirection: 327, uvIndex: 0, sunrise: "06:39", sunset: "16:27" },
        { condition: "CLOUDY", temperatureMax: 11.9, temperatureMin: 7.3, precipitationProbability: 36, windSpeedMax: 8.7, windDirection: 288, uvIndex: 1, sunrise: "06:40", sunset: "16:27" },
      ]),
    } satisfies DailyForecast,
  ],
  // Longyearbyen: noche polar (daily-longyearbyen-polar-night.json): sin amanecer ni atardecer.
  [
    2729907,
    {
      measurementSystem: "METRIC",
      days: days("2026-12-04", [
        { condition: "SNOW", temperatureMax: -0.9, temperatureMin: -3.8, precipitationProbability: 84, windSpeedMax: 7.6, windDirection: 142, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -1.1, temperatureMin: -7.9, precipitationProbability: 73, windSpeedMax: 9.4, windDirection: 142, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -4.7, temperatureMin: -7.9, precipitationProbability: 37, windSpeedMax: 7.7, windDirection: 141, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -1.3, temperatureMin: -4.6, precipitationProbability: 47, windSpeedMax: 14.1, windDirection: 26, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -0.5, temperatureMin: -3.1, precipitationProbability: 25, windSpeedMax: 16.5, windDirection: 113, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -0.5, temperatureMin: -2.9, precipitationProbability: 53, windSpeedMax: 25.1, windDirection: 132, uvIndex: 0 },
        { condition: "SNOW", temperatureMax: -2.4, temperatureMin: -10.2, precipitationProbability: 32, windSpeedMax: 23.6, windDirection: 99, uvIndex: 0 },
      ]),
    } satisfies DailyForecast,
  ],
  // Trelew: datos ausentes (FR-014, FR-015) y ceros que no son ausentes.
  [
    3833883,
    {
      measurementSystem: "METRIC",
      days: days("2026-12-04", [
        { condition: "CLEAR", temperatureMax: 26.1, temperatureMin: 11.4, precipitationProbability: 0, windSpeedMax: 0, windDirection: 0, uvIndex: 10, sunrise: "06:02", sunset: "20:44" },
        { temperatureMax: 23.5, precipitationProbability: 15, windSpeedMax: 35.2, windDirection: 250, sunrise: "06:02", sunset: "20:45" },
        { condition: "PARTLY_CLOUDY", temperatureMax: 21.8, temperatureMin: 9.7, precipitationProbability: 5, windSpeedMax: 28.9, uvIndex: 9, sunrise: "06:02" },
        { condition: "CLOUDY", temperatureMax: 19.4, temperatureMin: 10.2, precipitationProbability: 20, windSpeedMax: 22.1, windDirection: 225, uvIndex: 7, sunrise: "06:02", sunset: "20:47" },
        { condition: "RAIN", temperatureMax: 17.6, temperatureMin: 9.1, precipitationProbability: 65, windSpeedMax: 30.4, windDirection: 200, uvIndex: 5, sunrise: "06:02", sunset: "20:48" },
        { condition: "CLEAR", temperatureMax: 24.9, temperatureMin: 8.5, precipitationProbability: 0, windSpeedMax: 18.7, windDirection: 270, uvIndex: 10, sunrise: "06:02", sunset: "20:49" },
        { condition: "PARTLY_CLOUDY", temperatureMax: 25.3, temperatureMin: 12, precipitationProbability: 10, windSpeedMax: 20.6, windDirection: 290, uvIndex: 9, sunrise: "06:02", sunset: "20:49" },
      ]),
    } satisfies DailyForecast,
  ],
]);

/** Clima completo con la condición indicada; sin `isDay` si no se indica (003). */
function conditionWeather(condition: WeatherCondition, isDay?: boolean): CurrentWeather {
  const weather: CurrentWeather = {
    measurementSystem: "METRIC",
    observedAt: "2026-11-01T02:00:00Z",
    stale: false,
    temperature: 22.4,
    precipitation: 0.4,
    windSpeed: 9.7,
    windDirection: 140,
    relativeHumidity: 64,
    pressure: 1012.3,
    visibility: 24,
    condition,
  };
  return isDay === undefined ? weather : { ...weather, isDay };
}

/** Las búsquedas que empiezan por "error" simulan un proveedor caído. */
const providerDown = { code: "PROVIDER_UNAVAILABLE" } satisfies components["schemas"]["Error"];

const defaultWeather = { measurementSystem: "METRIC", stale: false } satisfies CurrentWeather;

/** Igual que el proveedor: sin distinguir mayúsculas ni diacríticos, por inicio del nombre. */
function normalize(text: string): string {
  return text.normalize("NFD").replace(/\p{Diacritic}/gu, "").toLowerCase();
}

function search(query: string, offset: number, limit: number): CitySearchPage {
  const matches = cities.filter((city) => normalize(city.name).startsWith(normalize(query.trim())));
  return { items: matches.slice(offset, offset + limit), hasMore: matches.length > offset + limit };
}

function cityById(id: number): City {
  const city = cities.find((c) => c.id === id);
  if (city === undefined) throw new Error(`ciudad ${id} ausente en el backend simulado`);
  return city;
}

/**
 * Respuestas de `POST /api/v1/nearest-city` según la ubicación exacta (ya redondeada por el
 * navegador). Cualquier otra ubicación no tiene ciudad (`404 NO_CITY_FOUND`).
 */
const nearestByLocation: { location: UserLocation; status: number; body: NearestCity | ErrorBody; delayMs?: number }[] = [
  // Córdoba: el navegador en (-31.4167, -64.1833) envía (-31.42, -64.18).
  { location: { latitude: -31.42, longitude: -64.18 }, status: 200, body: { city: cityById(3860259), distance: 1.7 } },
  // La misma respuesta con demora, para descartar la detección si el usuario escribe (FR-006).
  {
    location: { latitude: -31.43, longitude: -64.19 },
    status: 200,
    body: { city: cityById(3860259), distance: 1.7 },
    delayMs: 1500,
  },
  // Ciudad lejana (US3, escenario 1).
  { location: { latitude: -32.95, longitude: -61.85 }, status: 200, body: { city: cityById(3838583), distance: 120.3 } },
  // Mar abierto: ninguna ciudad a 300 km o menos (FR-011b).
  { location: { latitude: -45, longitude: -50 }, status: 404, body: { code: "NO_CITY_FOUND" } },
  // Proveedor caído (FR-014).
  { location: { latitude: 0, longitude: 0 }, status: 502, body: providerDown },
];

// 005: un proveedor saturado responde 503 SERVICE_BUSY (service-busy.spec.ts). Dos ubicaciones,
// para que dos pruebas en paralelo no mezclen sus cuentas.
nearestByLocation.push({ location: { latitude: 15.5, longitude: 20.5 }, status: 503, body: serviceBusy });
nearestByLocation.push({ location: { latitude: 15.6, longitude: 20.6 }, status: 503, body: serviceBusy });

async function readJson(req: IncomingMessage): Promise<unknown> {
  let text = "";
  for await (const chunk of req) text += String(chunk);
  return JSON.parse(text) as unknown;
}

async function nearestCity(req: IncomingMessage, res: ServerResponse): Promise<void> {
  let location: UserLocation;
  try {
    location = (await readJson(req)) as UserLocation;
  } catch {
    return json(res, 400, { code: "INVALID_REQUEST" } satisfies ErrorBody);
  }
  record(`POST /api/v1/nearest-city ${location.latitude},${location.longitude}`);
  const match = nearestByLocation.find(
    (entry) => entry.location.latitude === location.latitude && entry.location.longitude === location.longitude,
  );
  if (match === undefined) return json(res, 404, { code: "NO_CITY_FOUND" } satisfies ErrorBody);
  if (match.delayMs !== undefined) await new Promise((resolve) => setTimeout(resolve, match.delayMs));
  return json(res, match.status, match.body);
}

/** La ciudad de las coordenadas de la consulta, si es una de las simuladas. */
function cityAt(params: URLSearchParams): City | undefined {
  const latitude = Number(params.get("latitude"));
  const longitude = Number(params.get("longitude"));
  return cities.find((c) => c.latitude === latitude && c.longitude === longitude);
}

function json(res: ServerResponse, status: number, body: unknown): void {
  res.writeHead(status, { "content-type": "application/json" });
  res.end(JSON.stringify(body));
}

const port = Number(process.argv[2] ?? 4010);

createServer((req, res) => {
  const url = new URL(req.url ?? "/", `http://127.0.0.1:${port}`);
  const params = url.searchParams;
  if (url.pathname === "/health") {
    return json(res, 200, { status: "UP" });
  }
  if (url.pathname === "/__stats") {
    return json(res, 200, { received: Object.fromEntries(received), cancelled: Object.fromEntries(cancelled) });
  }
  if (url.pathname.startsWith("/api/v1/")) record(`${req.method} ${url.pathname}${url.search}`);
  if (url.pathname === "/api/v1/cities") {
    const query = normalize(params.get("query") ?? "").trim();
    const offset = Number(params.get("offset") ?? 0);
    if (query.startsWith("error")) {
      return json(res, 502, providerDown);
    }
    // 005: "saturad..." (la búsqueda), "vill..." desde la segunda tanda y "lent..." (la respuesta tarda).
    // Cada prueba usa su propio texto ("saturado", "saturada"; "villa", "vill"), porque cuentan lo recibido.
    if (query.startsWith("saturad") || (query.startsWith("vill") && offset >= 5)) return json(res, 503, serviceBusy);
    if (query.startsWith("lent")) {
      return respondSlowly(res, `GET ${url.pathname}${url.search}`, { items: [], hasMore: false } satisfies CitySearchPage);
    }
    const page = search(params.get("query") ?? "", offset, Number(params.get("limit") ?? 5));
    return json(res, 200, page);
  }
  if (url.pathname === "/api/v1/nearest-city" && req.method === "POST") {
    void nearestCity(req, res);
    return;
  }
  if (url.pathname === "/api/v1/current-weather") {
    const city = cityAt(params);
    if (city !== undefined && currentWeatherDown.has(city.id)) return json(res, 502, providerDown);
    if (city !== undefined && currentWeatherBusy.has(city.id)) return json(res, 503, serviceBusy);
    if (city !== undefined && currentWeatherSlow.has(city.id)) {
      return respondSlowly(res, `GET ${url.pathname}${url.search}`, defaultWeather);
    }
    return json(res, 200, (city && weatherByCityId.get(city.id)) ?? defaultWeather);
  }
  if (url.pathname === "/api/v1/daily-forecast") {
    const city = cityAt(params);
    if (city !== undefined && dailyForecastDown.has(city.id)) return json(res, 502, providerDown);
    if (city !== undefined && dailyForecastBusy.has(city.id)) return json(res, 503, serviceBusy);
    return json(res, 200, (city && forecastByCityId.get(city.id)) ?? defaultForecast);
  }
  return json(res, 400, { code: "INVALID_REQUEST" });
}).listen(port, "127.0.0.1");
