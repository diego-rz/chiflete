import type { NextConfig } from "next";
import { securityHeaders } from "./src/lib/security-headers";

const nextConfig: NextConfig = {
  // Servidor mínimo para la imagen Docker (research R12).
  output: "standalone",
  // Ninguna respuesta identifica el producto (005, FR-037) ni publica la ruta de imágenes, que no se usa.
  poweredByHeader: false,
  images: { unoptimized: true },
  cacheComponents: true,
  partialPrefetching: true,
  // Las cinco cabeceras de protección también aquí: la guarda las pone en todas las respuestas, y esto las
  // mantiene en la página y la API si el canal de Node que usa dejara de emitir (005, research R6 y R7).
  headers() {
    return Promise.resolve([{ source: "/:path*", headers: securityHeaders() }]);
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
