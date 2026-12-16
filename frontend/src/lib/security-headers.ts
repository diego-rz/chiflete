/**
 * Cabeceras de protección del navegador (005, US4, FR-031 a FR-036, FR-039, research R7): una sola
 * definición, que usan la guarda de peticiones (`request-guard.ts`, que las pone en todas las respuestas,
 * también las que Next.js genera por su cuenta) y `headers()` de `next.config.ts` (que las mantiene en la
 * página y la API si el canal de Node que usa la guarda dejara de emitir).
 *
 * Los valores se comparan con la cadena exacta de research R7: el orden de las directivas importa.
 */

/** Una cabecera como la espera `headers()` de `next.config.ts`. */
export interface SecurityHeader {
  key: string;
  value: string;
}

/**
 * Política de recursos (FR-031, FR-032): solo el propio origen, sin objetos, sin marcos ajenos.
 *
 * Única relajación (FR-039): `script-src 'unsafe-inline'`, porque Next.js escribe en el HTML estático
 * scripts propios cuyo contenido cambia en cada build (research R7: un nonce exigiría generar cada página
 * por petición y los hashes no tienen soporte oficial). `style-src` no necesita relajación. En desarrollo
 * se añade `'unsafe-eval'`, que React usa solo ahí para reconstruir pilas de errores.
 */
export function contentSecurityPolicy(development: boolean): string {
  const scripts = development ? "'self' 'unsafe-inline' 'unsafe-eval'" : "'self' 'unsafe-inline'";
  return [
    "default-src 'self'",
    `script-src ${scripts}`,
    "style-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join("; ");
}

/** Las cinco cabeceras, una por nombre. Sin argumento, el entorno decide si es desarrollo. */
export function securityHeaders(development: boolean = process.env.NODE_ENV === "development"): SecurityHeader[] {
  return [
    { key: "Content-Security-Policy", value: contentSecurityPolicy(development) },
    // Navegadores sin `frame-ancestors` (FR-032).
    { key: "X-Frame-Options", value: "DENY" },
    { key: "X-Content-Type-Options", value: "nosniff" },
    { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
    { key: "Permissions-Policy", value: "geolocation=(self), camera=(), microphone=()" },
  ];
}

/**
 * Las respuestas de la API no las guardan el navegador ni los intermediarios (005, US8, FR-071): el único
 * plazo de lo que se reutiliza es el de las respuestas guardadas del backend (FR-061). La guarda la pone en
 * cada respuesta de `/api/*` y `headers()` de `next.config.ts` la mantiene en las que genera Next.js; con
 * `setHeader` y un solo valor queda una sola. No es una de las cinco de protección: las páginas sí se pueden guardar.
 */
export const API_CACHE_CONTROL: SecurityHeader = { key: "Cache-Control", value: "no-store" };
