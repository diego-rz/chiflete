package ar.chiflete.weather.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * El entorno local según {@code compose.yaml} (005, US5): lo único que se publica fuera de la red
 * interna es el frontend, en el 3000, y el backend se consulta en el 8081, el acceso de operación.
 *
 * <p>Lee los archivos tal como están en el repositorio, sin docker, sin red y sin resolver variables:
 * lo que se publica y lo que se consulta tiene que verse en el archivo, no depender del {@code .env}.
 *
 * <p>Las pruebas se ejecutan desde {@code backend/}, como el resto de las que leen el contrato.
 */
class LocalEnvironmentTest {

    private static final Path COMPOSE = Path.of("..", "compose.yaml");
    private static final Path APPLICATION = Path.of("src", "main", "resources", "application.yaml");

    /** Un puerto publicado: el del anfitrión y el del contenedor, tal como los declara el archivo. */
    private record Publication(String service, String published, String target) {
    }

    @Test
    @DisplayName("Del entorno local solo se publica el puerto 3000, el del frontend (005, FR-043)")
    void onlyThePort3000IsPublished() {
        List<Publication> publications = publications();

        assertThat(publications).as("puertos publicados por compose.yaml").isNotEmpty();
        assertThat(new TreeSet<>(publications.stream().map(Publication::published).toList()))
                .as("(005, FR-043) puertos del anfitrión que publica compose.yaml: %s", publications)
                .containsExactly("3000");
        assertThat(publications.stream().map(Publication::service).distinct().toList())
                .as("(005, FR-043) servicios que publican algún puerto").containsExactly("frontend");
    }

    @Test
    @DisplayName("El acceso de operación no se publica: ningún puerto lo expone y el backend no publica nada (005, FR-043)")
    void theOperationsPortIsNotPublished() {
        List<Publication> publications = publications();

        assertThat(publications.stream().map(Publication::target).toList())
                .as("(005, FR-043) puertos de contenedor publicados: %s", publications)
                .doesNotContain("8081", "8080");
        assertThat(publications.stream().filter(p -> p.service().equals("backend")).toList())
                .as("(005, FR-043) el backend queda en la red interna").isEmpty();
        services().forEach((name, service) -> assertThat(asMap(service).get("network_mode"))
                .as("(005, FR-043) el servicio %s no usa la red del anfitrión", name).isNotEqualTo("host"));
    }

    @Test
    @DisplayName("La salud del backend se consulta en el 8081, no en el puerto de la API (005, FR-040, FR-043)")
    void backendHealthIsCheckedOnTheOperationsPort() {
        Object healthcheck = asMap(services().get("backend")).get("healthcheck");
        assertThat(healthcheck).as("el backend declara un healthcheck").isNotNull();
        Object test = asMap(healthcheck).get("test");
        assertThat(test).as("el healthcheck declara qué ejecutar").isNotNull();
        String command = test instanceof List<?> list ? String.join(" ", list.stream().map(String::valueOf).toList())
                : String.valueOf(test);

        assertThat(command).as("(005, FR-040) la salud se consulta en el puerto de operación")
                .contains("/dev/tcp/127.0.0.1/8081").contains("/actuator/health").contains("status").contains("UP");
        assertThat(command).as("(005, FR-040) ya no se consulta en el puerto de la API").doesNotContain("8080");
    }

    @Test
    @DisplayName("El backend sirve la salud y las métricas, por omisión, en el 8081 y con MANAGEMENT_PORT (005, FR-040)")
    void operationsPortDefaultsTo8081() {
        Map<String, Object> application = load(APPLICATION);
        Object management = application.get("management");
        assertThat(management).as("application.yaml declara management").isNotNull();
        Object server = asMap(management).get("server");
        assertThat(server).as("application.yaml declara management.server (acceso distinto del de la API)")
                .isNotNull();

        assertThat(String.valueOf(asMap(server).get("port")))
                .as("(005, FR-040) management.server.port, que compose consulta en el 8081")
                .isEqualTo("${MANAGEMENT_PORT:8081}");
    }

    @Test
    @DisplayName("El frontend sigue llegando a la API del backend, no al acceso de operación (005, FR-040)")
    void frontendKeepsUsingTheApiPort() {
        Object environment = asMap(services().get("frontend")).get("environment");
        assertThat(environment).as("el frontend declara su entorno").isNotNull();

        assertThat(String.valueOf(asMap(environment).get("BACKEND_URL")))
                .as("(005, FR-040) la API sigue en el 8080 y el frontend no usa el acceso de operación")
                .isEqualTo("http://backend:8080");
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    private static Map<String, Object> load(Path file) {
        assertThat(file).as("archivo que lee la prueba").exists();
        try (Reader reader = Files.newBufferedReader(file)) {
            Object document = new Yaml().load(reader);
            return asMap(document);
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + file, e);
        }
    }

    private static Map<String, Object> services() {
        Object services = load(COMPOSE).get("services");
        assertThat(services).as("compose.yaml declara servicios").isNotNull();
        return asMap(services);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).as("se esperaba un objeto YAML").isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    /** Todos los puertos que publican los servicios, en sintaxis corta ({@code 3000:3000}) o larga. */
    private static List<Publication> publications() {
        List<Publication> publications = new ArrayList<>();
        services().forEach((name, service) -> {
            Object ports = asMap(service).get("ports");
            if (ports == null) {
                return;
            }
            assertThat(ports).as("ports del servicio %s", name).isInstanceOf(List.class);
            for (Object port : (List<?>) ports) {
                publications.add(publication(name, port));
            }
        });
        return publications;
    }

    private static Publication publication(String service, Object port) {
        if (port instanceof Map<?, ?> longSyntax) {
            Object published = longSyntax.get("published");
            return new Publication(service, published == null ? "" : String.valueOf(published),
                    String.valueOf(longSyntax.get("target")));
        }
        // Sintaxis corta: [ip:]publicado:contenedor[/protocolo]; con un solo número, el anfitrión elige el suyo.
        String text = String.valueOf(port);
        String withoutProtocol = text.contains("/") ? text.substring(0, text.indexOf('/')) : text;
        String[] parts = withoutProtocol.split(":");
        return switch (parts.length) {
            case 1 -> new Publication(service, "", parts[0]);
            case 2 -> new Publication(service, parts[0], parts[1]);
            default -> new Publication(service, parts[parts.length - 2], parts[parts.length - 1]);
        };
    }
}
