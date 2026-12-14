package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import ar.chiflete.weather.support.RawHttp;
import ar.chiflete.weather.support.RawHttp.Response;

/**
 * Una consulta mal formada a las métricas es un error del cliente: 400 y ningún registro de error, sin
 * la ruta, la etiqueta ni el valor enviados (005, FR-030, FR-027). Con la aplicación completa y sockets,
 * en el acceso de operación y en el de la API (que no publica las métricas: 404).
 *
 * <p>Complementa a {@code OperationsAccessTest}, que está protegida. Ninguna petición llega a un proveedor.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0"})
@ExtendWith(OutputCaptureExtension.class)
class OperationsClientErrorsTest {

    private static final String METRIC = "/actuator/metrics/jvm.memory.used";

    @LocalServerPort
    int apiPort;

    @LocalManagementPort
    int operationsPort;

    @ParameterizedTest(name = "GET {0} en el acceso de operación: 400, sin datos del cliente en el cuerpo ni en el registro (005, FR-030)")
    @ValueSource(strings = {
            METRIC + "?tag=Zqxwv",
            METRIC + "?tag=Zqxwv%ZZ",
            METRIC + "?tag=%ZZ",
            "/actuator/health?Zqxwv=%ZZ"})
    void aMalformedQueryIsAClientErrorInTheOperationsAccess(String target, CapturedOutput output) {
        Response response = get(operationsPort, target);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(400);
        assertThat(response.body()).doesNotContain("Zqxwv").doesNotContain("jvm.memory").doesNotContain("tag")
                .satisfiesAnyOf(body -> assertThat(body).isEmpty(),
                        body -> assertThat(body).isEqualTo("{\"code\":\"INVALID_REQUEST\"}"));
        assertThat(output.getAll()).as("(005, FR-030) el registro no tiene errores ni datos del cliente")
                .doesNotContain("\"level\":\"ERROR\"").doesNotContain("Unexpected error").doesNotContain("Zqxwv");
    }

    @ParameterizedTest(name = "GET {0} en el acceso de la API: 404 y no 500 (005, FR-030, FR-041)")
    @ValueSource(strings = {METRIC + "?tag=Zqxwv", METRIC + "?tag=Zqxwv%ZZ", METRIC + "?tag=%ZZ"})
    void aMalformedQueryIsNotFoundInTheApiAccess(String target, CapturedOutput output) {
        Response response = get(apiPort, target);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertThat(response.body()).doesNotContain("Zqxwv");
        assertThat(output.getAll()).doesNotContain("\"level\":\"ERROR\"").doesNotContain("Zqxwv");
    }

    @ParameterizedTest(name = "GET {0} en el acceso de operación: 404 con el cuerpo del contrato, no el de otra operación (005, FR-027, FR-042)")
    @ValueSource(strings = {
            "/actuator/metrics/../health",
            "/actuator/metrics/%2e%2e/health",
            "/actuator/metrics/%2E%2E/health",
            "/actuator/metrics/..;/health",
            "/actuator/health/./liveness",
            "/actuator/health;x=1",
            "/actuator/metrics/jvm.memory.used/.."})
    void anAmbiguousPathIsNotFoundInTheOperationsAccess(String target, CapturedOutput output) {
        Response response = get(operationsPort, target);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertThat(response.body()).isEqualTo("{\"code\":\"INVALID_REQUEST\"}");
        assertThat(output.getAll()).doesNotContain("\"level\":\"ERROR\"");
    }

    @Test
    @DisplayName("Una consulta bien formada a las métricas sigue respondiendo 200 (005, FR-040)")
    void aWellFormedQueryStillWorks() {
        assertThat(get(operationsPort, METRIC + "?tag=area:heap").status()).isEqualTo(200);
    }

    private static Response get(int port, String target) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("GET", target));
            return http.readResponse(Duration.ofSeconds(10));
        }
    }
}
