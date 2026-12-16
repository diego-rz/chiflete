// @vitest-environment node
import { afterEach, describe, expect, it, vi } from "vitest";
import nextConfig from "../../../next.config";
import { API_CACHE_CONTROL, contentSecurityPolicy, securityHeaders } from "@/lib/security-headers";

/**
 * Cabeceras de protección del navegador (005, US4, FR-031 a FR-036, FR-039, research R7). Con el servidor
 * real, que cada tipo de respuesta las lleve con estos valores lo comprueba `tests/e2e/browser-protections.spec.ts`;
 * aquí, la definición única y su entorno: `'unsafe-eval'` solo en desarrollo.
 */

const PRODUCTION_POLICY =
  "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self'; object-src 'none'; " +
  "base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

afterEach(() => {
  vi.unstubAllEnvs();
});

describe("política de recursos (FR-031, FR-032, FR-039)", () => {
  it("en producción es la de research R7, con la única relajación de los scripts en línea", () => {
    expect(contentSecurityPolicy(false)).toBe(PRODUCTION_POLICY);
    expect(contentSecurityPolicy(false)).not.toContain("unsafe-eval");
  });

  it("en desarrollo solo se añade 'unsafe-eval', y solo a los scripts", () => {
    const development = contentSecurityPolicy(true);

    expect(development).toBe(PRODUCTION_POLICY.replace("'unsafe-inline';", "'unsafe-inline' 'unsafe-eval';"));
    expect(development.match(/unsafe-eval/g)).toHaveLength(1);
    expect(development).toContain("script-src 'self' 'unsafe-inline' 'unsafe-eval';");
  });

  it("el estilo y las demás directivas no tienen relajación", () => {
    const policy = contentSecurityPolicy(false);

    expect(policy).toContain("style-src 'self';");
    expect(policy.match(/unsafe-inline/g)).toHaveLength(1);
  });
});

describe("las cinco cabeceras (FR-031 a FR-036)", () => {
  it("son exactamente las de research R7, una por nombre", () => {
    expect(securityHeaders(false)).toEqual([
      { key: "Content-Security-Policy", value: PRODUCTION_POLICY },
      { key: "X-Frame-Options", value: "DENY" },
      { key: "X-Content-Type-Options", value: "nosniff" },
      { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
      { key: "Permissions-Policy", value: "geolocation=(self), camera=(), microphone=()" },
    ]);
  });

  it("sin argumento decide por el entorno: producción sin 'unsafe-eval', desarrollo con él", () => {
    vi.stubEnv("NODE_ENV", "production");
    expect(JSON.stringify(securityHeaders())).not.toContain("unsafe-eval");

    vi.stubEnv("NODE_ENV", "development");
    expect(JSON.stringify(securityHeaders())).toContain("'unsafe-eval'");

    vi.stubEnv("NODE_ENV", "test");
    expect(JSON.stringify(securityHeaders())).not.toContain("unsafe-eval");
  });
});

describe("next.config.ts (FR-037, FR-038)", () => {
  it("no publica X-Powered-By ni la ruta de optimización de imágenes", () => {
    expect(nextConfig.poweredByHeader).toBe(false);
    expect(nextConfig.images?.unoptimized).toBe(true);
  });

  it("headers() aplica las cinco cabeceras a todas las rutas, páginas y API incluidas", async () => {
    const rules = await nextConfig.headers?.();

    expect(rules?.[0]).toEqual({ source: "/:path*", headers: securityHeaders() });
  });

  it("headers() añade Cache-Control: no-store solo a la API, sin duplicar las cinco (005, FR-071)", async () => {
    const rules = await nextConfig.headers?.();

    expect(rules).toEqual([
      { source: "/:path*", headers: securityHeaders() },
      { source: "/api/:path*", headers: [{ key: "Cache-Control", value: "no-store" }] },
    ]);
    expect(securityHeaders().map(({ key }) => key.toLowerCase())).not.toContain("cache-control");
  });
});

describe("Cache-Control de la API (005, US8, FR-071)", () => {
  it("es no-store: el único plazo de lo reutilizado es el de las respuestas guardadas del backend", () => {
    expect(API_CACHE_CONTROL).toEqual({ key: "Cache-Control", value: "no-store" });
  });
});
