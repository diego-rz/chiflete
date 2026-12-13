import type { operations } from "@/lib/api-types";
import { callBackend } from "@/lib/backend-client";

type DailyForecastQuery = operations["getDailyForecast"]["parameters"]["query"];

/**
 * GET /api/daily-forecast?latitude&longitude → backend GET /api/v1/daily-forecast (004).
 * Las coordenadas son las de la ciudad mostrada, nunca la ubicación del usuario (FR-032).
 */
export async function GET(request: Request): Promise<Response> {
  const params = new URL(request.url).searchParams;
  const query: DailyForecastQuery = {
    latitude: Number(params.get("latitude")),
    longitude: Number(params.get("longitude")),
  };
  const search = new URLSearchParams({
    latitude: String(query.latitude),
    longitude: String(query.longitude),
  });
  return callBackend("DAILY_FORECAST", `/api/v1/daily-forecast?${search.toString()}`, undefined, request.signal);
}
