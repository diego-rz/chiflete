package ar.chiflete.weather.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import ar.chiflete.weather.ChifleteApplication;

/**
 * El acceso de operación no puede compartir puerto con la API (005, FR-040): sus filtros se apilarían en un
 * mismo contexto y todo respondería 404. Un valor así impide arrancar, como un tope no válido.
 */
class OperationsPortCheckTest {

    @Test
    @DisplayName("Dos puertos fijos iguales impiden arrancar, sin repetir el valor (005, FR-040)")
    void equalFixedPortsAreRejected() {
        MockEnvironment environment = new MockEnvironment().withProperty("server.port", "8080")
                .withProperty("management.server.port", "8080");

        assertThatThrownBy(() -> new OperationsPortCheck(environment))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("8080");
    }

    @Test
    @DisplayName("Sin server.port, la API usa el 8080: MANAGEMENT_PORT=8080 impide arrancar (005, FR-040)")
    void thePortOfTheApiDefaultsTo8080() {
        MockEnvironment environment = new MockEnvironment().withProperty("management.server.port", "8080");

        assertThatThrownBy(() -> new OperationsPortCheck(environment)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Puertos distintos, aleatorios o ausentes no se rechazan (005, FR-040)")
    void otherCombinationsAreAccepted() {
        for (String[] ports : new String[][] {{"8080", "8081"}, {"0", "0"}, {"8080", "0"}, {"8080", null},
                {null, "8081"}, {null, null}}) {
            MockEnvironment environment = new MockEnvironment();
            if (ports[0] != null) {
                environment.setProperty("server.port", ports[0]);
            }
            if (ports[1] != null) {
                environment.setProperty("management.server.port", ports[1]);
            }
            assertThatCode(() -> new OperationsPortCheck(environment)).as(String.join("/",
                    String.valueOf(ports[0]), String.valueOf(ports[1]))).doesNotThrowAnyException();
        }
    }

    @Test
    @DisplayName("La aplicación no arranca con MANAGEMENT_PORT igual al puerto de la API (005, FR-040)")
    void theApplicationDoesNotStartWithEqualPorts() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        SpringApplicationBuilder builder = new SpringApplicationBuilder(ChifleteApplication.class)
                .web(WebApplicationType.SERVLET);
        // Como argumentos: los de las propiedades por omisión del builder pierden ante los archivos de configuración.
        String[] arguments = {"--server.port=" + port, "--management.server.port=" + port};

        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext context = builder.run(arguments)) {
                assertThat(context.isRunning()).as("la aplicación arrancó con los dos puertos iguales").isFalse();
            }
        }).hasStackTraceContaining("MANAGEMENT_PORT");
    }
}
