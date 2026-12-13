package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import ar.chiflete.weather.support.RawHttp;

/**
 * El conector no registra el contenido de las peticiones del cliente (005, FR-053, Principio V). Dos loggers de
 * Tomcat escriben, en INFO o en DEBUG, lo recibido en una petición mal formada: el procesador HTTP (la línea de
 * cabecera, la primera vez en INFO y después en DEBUG) y el analizador de la cabecera {@code Cookie} (la
 * cabecera con una cookie no válida). Ninguno debe llegar al registro, ni en el acceso de la API ni en el de
 * operación.
 *
 * <p>Con la aplicación completa y sockets. Ninguna petición llega a un proveedor.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0"})
@ExtendWith(OutputCaptureExtension.class)
class ConnectorLogPrivacyTest {

    private static final String PROCESSOR = "org.apache.coyote.http11.Http11Processor";
    private static final String COOKIE_PARSER = "org.apache.tomcat.util.http.parser.Cookie";
    private static final String API = "/api/v1/cities?query=cor";

    @LocalServerPort
    int apiPort;

    @LocalManagementPort
    int operationsPort;

    @Autowired
    LoggingSystem loggingSystem;

    /** Cada caso lleva su marcador, que no puede aparecer en ninguna línea del registro. */
    static Stream<Arguments> malformedRequests() {
        String longValue = "x".repeat(70_000);
        return Stream.of(
                of("cabecera con espacio en el nombre", "Zqxwva", API, "Zqxwva Marcador: valor"),
                of("cabecera sin dos puntos", "Zqxwvb", API, "Zqxwvb sin separador"),
                of("cabecera con byte nulo", "Zqxwvc", API, "X-Dato: Zqxwvc\u0000valor"),
                of("cookie con comilla suelta", "Zqxwvd", API, "Cookie: Qwzrt=Zqxwvd\"dor valor"),
                of("cookie con carácter no válido en el nombre", "Zqxwve", API, "Cookie: Zqxwve(x)=valor"),
                of("cookie de versión desconocida", "Zqxwvf", API, "Cookie: $Version=Zqxwvf; a=b"),
                of("cookie sin nombre", "Zqxwvg", API, "Cookie: =Zqxwvg; a=b"),
                of("segunda cookie no válida", "Zqxwvh", API, "Cookie: a=b; c=Zqxwvh\"d"),
                of("Host no válido", "Zqxwvi", API, "Host: Zqxwvi_no<valido>"),
                of("Host con puerto no válido", "Zqxwvj", API, "Host: localhost:Zqxwvj"),
                of("Content-Length no numérico", "Zqxwvk", API, "Content-Length: Zqxwvk"),
                of("Transfer-Encoding desconocido", "Zqxwvl", API, "Transfer-Encoding: Zqxwvl"),
                of("Expect desconocido", "Zqxwvm", API, "Expect: Zqxwvm"),
                of("Accept-Language no válido", "Zqxwvn", API, "Accept-Language: Zqxwvn;q=x;;"),
                of("Range no válido", "Zqxwvo", API, "Range: bytes=Zqxwvo"),
                of("Content-Type no válido", "Zqxwvp", API, "Content-Type: Zqxwvp/;charset=Zqxwvp"),
                of("Connection desconocido", "Zqxwvq", API, "Connection: Zqxwvq"),
                of("Upgrade desconocido", "Zqxwvr", API, "Upgrade: Zqxwvr"),
                of("X-Forwarded-For no válido", "Zqxwvs", API, "X-Forwarded-For: Zqxwvs"),
                of("cabecera con bytes no ASCII", "Zqxwvt", API, "X-Dato: Zqxwvtéÿ"),
                of("cabecera desmesurada", "Zqxwvu", API, "X-Dato: Zqxwvu" + longValue),
                of("ruta con codificación rota", "Zqxwvv", "/api/v1/Zqxwvv%ZZ"),
                of("consulta con codificación rota", "Zqxwvw", "/api/v1/cities?Zqxwvw=%ZZ"),
                of("barra codificada", "Zqxwvx", "/api/v1/Zqxwvx%2Fcities"),
                of("ruta con caracteres no válidos", "Zqxwvy", "/api/v1/Zqxwvy{x}|^"),
                of("consulta con caracteres no válidos", "Zqxwvz", "/api/v1/cities?q=Zqxwvz{x}|^"),
                of("parámetros de ruta", "Zqxwv1", "/api/v1/cities;Zqxwv1=x"),
                Arguments.of("método no válido", "Zqxwv4", "ZQXWV4(} /api/v1/cities HTTP/1.1\r\nHost: x\r\n\r\n"),
                Arguments.of("versión no válida", "Zqxwv5", "GET /api/v1/cities HTTP/Zqxwv5\r\nHost: x\r\n\r\n"),
                Arguments.of("línea de petición sin versión", "Zqxwv6", "GET /api/v1/Zqxwv6\r\n\r\n"));
    }

    private static Arguments of(String label, String marker, String target, String... headers) {
        return Arguments.of(label, marker, RawHttp.head("GET", target, headers));
    }

    @ParameterizedTest(name = "{0}: no deja ningún fragmento de lo enviado en el registro (005, FR-053)")
    @MethodSource("malformedRequests")
    void aMalformedRequestLeavesNoClientDataInTheLog(String label, String marker, String request,
            CapturedOutput output) {
        send(apiPort, request);
        send(operationsPort, request.replace("/api/v1/cities", "/actuator/health"));

        assertThat(leaks(output.getAll(), marker)).as("(005, FR-053) %s: líneas del registro con el marcador", label)
                .isEmpty();
    }

    @Test
    @DisplayName("Una cookie no válida no deja nada en el registro, ni en INFO ni en DEBUG (005, FR-053)")
    void anInvalidCookieLeavesNothingInTheLog(CapturedOutput output) {
        send(apiPort, RawHttp.head("GET", API, "Cookie: Qwzrt=Zqxwv2\"dor valor"));
        send(apiPort, RawHttp.head("GET", API, "Cookie: Qwzrt=Zqxwv3\"dor valor"));

        assertThat(output.getAll()).doesNotContain("Zqxwv2").doesNotContain("Zqxwv3")
                .doesNotContain("A cookie header was received");
    }

    @Test
    @DisplayName("Los loggers del conector con datos del cliente no escriben en INFO ni DEBUG (005, FR-053)")
    void connectorLoggersDoNotWriteInfoOrDebug() {
        // Tomcat limita la línea INFO a una vez por procesador: sin esta comprobación, el resultado de las
        // pruebas anteriores dependería de qué petición la haya provocado antes. No se exige OFF: los errores
        // del conector (un 500, un fallo al terminar la respuesta) deben seguir registrándose.
        for (String logger : List.of(PROCESSOR, COOKIE_PARSER)) {
            LoggerConfiguration configuration = loggingSystem.getLoggerConfiguration(logger);
            assertThat(configuration).as("(005, FR-053) el logger %s está configurado", logger).isNotNull();
            assertThat(configuration.getEffectiveLevel()).as("nivel efectivo de %s", logger)
                    .isNotIn(LogLevel.TRACE, LogLevel.DEBUG, LogLevel.INFO);
        }
    }

    private static List<String> leaks(String log, String marker) {
        List<String> lines = new ArrayList<>();
        for (String line : log.split("\n")) {
            if (line.contains(marker)) {
                lines.add(line.length() > 400 ? line.substring(0, 400) : line);
            }
        }
        return lines;
    }

    private static void send(int port, String request) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(request);
            http.readResponse(Duration.ofSeconds(5));
        } catch (AssertionError | IllegalStateException noResponse) {
            // Algunas peticiones cortan la conexión sin responder: lo que importa es el registro.
        }
    }
}
