import type { components } from "@/lib/api-types";

type ErrorBody = components["schemas"]["Error"];

/**
 * Cómo se muestra un fallo (005, FR-014): `busy` es el servicio saturado; `failure`, todo lo demás.
 * Cada estado de pantalla con error lleva uno, y el componente de error elige el texto.
 */
export type FailureKind = "busy" | "failure";

/**
 * Respuesta no correcta del proxy, con su estado y el código del contrato si el cuerpo lo traía. Ni
 * el mensaje ni nada más del cuerpo se conservan: la petición puede llevar texto buscado o ubicación.
 */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code?: string,
  ) {
    super(String(status));
  }
}

/** "Saturado" solo con el estado 503 y el código `SERVICE_BUSY`; cualquier otra cosa es un fallo corriente (SC-002). */
export function failureKind(error: unknown): FailureKind {
  return error instanceof ApiError && error.status === 503 && error.code === "SERVICE_BUSY" ? "busy" : "failure";
}

/** Código del contrato del cuerpo de un error, o `undefined` si no es JSON o no lo trae. */
async function codeOf(response: Response): Promise<string | undefined> {
  try {
    const body = (await response.json()) as Partial<ErrorBody> | null;
    return typeof body?.code === "string" ? body.code : undefined;
  } catch {
    return undefined;
  }
}

/**
 * El único `fetch` del navegador hacia el proxy: devuelve el JSON de una respuesta correcta y lanza
 * `ApiError` con el estado y el código en las demás. Los fallos de red y los abortos se propagan tal cual.
 */
export async function fetchJson<T>(input: string, init?: RequestInit): Promise<T> {
  const response = await fetch(input, init);
  if (!response.ok) throw new ApiError(response.status, await codeOf(response));
  return (await response.json()) as T;
}
