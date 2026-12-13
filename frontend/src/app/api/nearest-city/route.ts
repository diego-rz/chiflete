import type { components } from "@/lib/api-types";
import { callBackend } from "@/lib/backend-client";

type UserLocation = components["schemas"]["UserLocation"];
type ErrorBody = components["schemas"]["Error"];

/**
 * POST /api/nearest-city → backend POST /api/v1/nearest-city (contract/openapi.yaml, 002). La
 * ubicación viaja en el cuerpo, nunca en la URL, y no se registra (FR-020).
 */
export async function POST(request: Request): Promise<Response> {
  let location: UserLocation;
  try {
    location = (await request.json()) as UserLocation;
  } catch {
    const body: ErrorBody = { code: "INVALID_REQUEST" };
    return Response.json(body, { status: 400 });
  }
  const forwarded: UserLocation = { latitude: location.latitude, longitude: location.longitude };
  return callBackend(
    "NEAREST_CITY",
    "/api/v1/nearest-city",
    { method: "POST", body: JSON.stringify(forwarded) },
    request.signal,
  );
}
