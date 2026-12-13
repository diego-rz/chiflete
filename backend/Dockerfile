# Contexto de build: raíz del repositorio (incluye contract/). Ver compose.yaml.
# Las imágenes se fijan por etiqueta y por índice (@sha256); Dependabot propone el cambio de ambos.
FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /workspace
COPY contract/ contract/
COPY backend/.mvn/ backend/.mvn/
COPY backend/mvnw backend/pom.xml backend/
WORKDIR /workspace/backend
# Esta imagen no trae `unzip`, así que el wrapper descarga la distribución de Maven como .tar.gz, que tiene otra
# suma que el .zip de maven-wrapper.properties. Se sustituye por la del .tar.gz (SHA-256 de apache-maven-3.10.0-bin.tar.gz);
# si la imagen trajera `unzip`, la validación del wrapper fallaría y detendría la construcción.
RUN sed -i "s/^distributionSha256Sum=.*/distributionSha256Sum=a46cc51bc74fa23fd267c7a0b9132b146dcf526da60d31aa5174e565632e9e0e/" \
    .mvn/wrapper/maven-wrapper.properties
# Descarga las dependencias en una capa propia para reutilizarla entre builds.
RUN ./mvnw -B -q dependency:go-offline
COPY backend/src/ src/
RUN ./mvnw -B -q -DskipTests package

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
RUN useradd --system --uid 10001 chiflete
WORKDIR /app
COPY --from=build /workspace/backend/target/chiflete-backend-*.jar app.jar
USER chiflete
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
