import { connection } from "next/server";
import { notFound, unknownRouteMethods } from "@/lib/api-responses";

/**
 * Toda ruta de `/api/` que no se publica responde 404 con el cuerpo de error del contrato, con cualquier
 * método y en cualquier forma (005, FR-027, FR-028, FR-080). Sin esta ruta, Next.js respondería con su página 404
 * en HTML. Las rutas publicadas (`cities`, `current-weather`, `daily-forecast`, `nearest-city`) son más
 * específicas y tienen prioridad; la guarda de peticiones dirige aquí los caminos con barra final o con
 * codificación no válida (`src/lib/request-guard.ts`).
 */
export async function GET(): Promise<Response> {
  // Se responde en cada petición: sin esto Next.js generaría la respuesta una sola vez al compilar.
  await connection();
  return notFound();
}

export const { POST, PUT, PATCH, DELETE, OPTIONS } = unknownRouteMethods();
