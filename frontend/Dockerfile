# Contexto de build: raíz del repositorio (incluye contract/). Ver compose.yaml.
# Las imágenes se fijan por etiqueta y por índice (@sha256); Dependabot propone el cambio de ambos.
FROM node:24-alpine@sha256:0b019592717d952c939500c73f855a8441f7b6d0b9ad4b4cdcaf086c7de477c4 AS base

FROM base AS build
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY contract/ /workspace/contract/
COPY frontend/ ./
# `npm run build` regenera los tipos del contrato (prebuild → generate:api) y compila.
ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM base
# La imagen final solo ejecuta `node server.js`: se borran los gestores de paquetes y sus restos. Se hace como
# root, antes de USER, y sin llaves {a,b}, que el sh de Alpine no expande.
RUN rm -rf /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack /usr/local/bin/yarn /usr/local/bin/yarnpkg \
    /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack /opt/yarn-v1.22.22
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
COPY --from=build --chown=node:node /workspace/frontend/.next/standalone ./
COPY --from=build --chown=node:node /workspace/frontend/.next/static ./.next/static
USER node
EXPOSE 3000
CMD ["node", "server.js"]
