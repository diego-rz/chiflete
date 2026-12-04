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
  const match = nearestByLocation.find(
    (entry) => entry.location.latitude === location.latitude && entry.location.longitude === location.longitude,
  );
  if (match === undefined) return json(res, 404, { code: "NO_CITY_FOUND" } satisfies ErrorBody);
  if (match.delayMs !== undefined) await new Promise((resolve) => setTimeout(resolve, match.delayMs));
  return json(res, match.status, match.body);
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
  if (url.pathname === "/api/v1/cities") {
    if (normalize(params.get("query") ?? "").trim().startsWith("error")) {
      return json(res, 502, providerDown);
    }
    const page = search(params.get("query") ?? "", Number(params.get("offset") ?? 0), Number(params.get("limit") ?? 5));
    return json(res, 200, page);
  }
  if (url.pathname === "/api/v1/nearest-city" && req.method === "POST") {
    void nearestCity(req, res);
    return;
  }
  if (url.pathname === "/api/v1/current-weather") {
    const latitude = Number(params.get("latitude"));
    const longitude = Number(params.get("longitude"));
    const city = cities.find((c) => c.latitude === latitude && c.longitude === longitude);
    return json(res, 200, (city && weatherByCityId.get(city.id)) ?? defaultWeather);
  }
  return json(res, 400, { code: "INVALID_REQUEST" });
}).listen(port, "127.0.0.1");
