package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import ar.chiflete.weather.support.RawHttp;
import ar.chiflete.weather.support.RawHttp.Response;
import ar.chiflete.weather.support.RawHttp.Streamed;

/**
 * Información operativa separada de la API (005, US5), contra el servidor real, con sockets y con los dos
 * puertos aleatorios: el de la API y el de operación. Es lo único que ve un cliente que llega por uno
 * u otro acceso.
 *
 * <ul>
 *   <li>El acceso de la API no publica salud ni métricas: 404 (FR-041).
 *   <li>El de operación ofrece solo la salud, sin detalles, y las métricas, con el contenido de antes
 *       (FR-040, FR-042).
 *   <li>Allí, toda otra ruta, incluido el índice de Actuator y las de la API, es un 404 y todo método
 *       que la ruta no admite, un 405 (FR-027); no se lee el contenido que se envíe (FR-081); la
 *       respuesta no repite la ruta pedida ni lleva cabeceras que identifiquen el producto (FR-037).
 * </ul>
 *
 * <p>Que el puerto por omisión sea el 8081 y que compose lo consulte ahí lo comprueba
 * {@code LocalEnvironmentTest}. Aquí el de operación se pide aleatorio para no chocar con otros
 * contextos ni con un servidor local.
 *
 * <p>Ninguna petición de esta clase llega a un proveedor: las de la API que se envían al acceso de
 * operación llevan parámetros no válidos, de modo que, si algún día se sirvieran allí, responderían
 * 400 sin salir a la red.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0"})
class OperationsAccessTest {

    private static final String INVALID_REQUEST = "{\"code\":\"INVALID_REQUEST\"}";
    private static final String JSON = "application/json";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final long MEGABYTE = 1024L * 1024;
    private static final long OFFERED = 300 * MEGABYTE;
    /** Lo que puede haber entregado el cliente cuando el servidor corta (como en las pruebas de US3). */
    private static final long BOUNDED = 64 * MEGABYTE;
    private static final Duration RESPONSE_WAIT = Duration.ofSeconds(10);
    private static final Duration CUT_GRACE = Duration.ofSeconds(5);

    private static final Set<String> PRODUCT_HEADERS = Set.of("server", "x-powered-by", "x-aspnet-version",
            "x-aspnetmvc-version", "x-generator", "x-application-context", "x-runtime", "x-version", "x-served-by",
            "x-backend-server", "via");

    /** Nombres de productos y plataformas que ninguna cabecera puede publicar. */
    private static final Pattern PRODUCT_NAMES = Pattern.compile(
            "tomcat|spring|jetty|undertow|netty|apache|coyote|\\bjava\\b|\\bjdk\\b|next\\.?js|\\bnode\\b|\\bexpress\\b",
            Pattern.CASE_INSENSITIVE);

    @LocalServerPort
    int apiPort;

    @LocalManagementPort
    int operationsPort;

    // =====================================================================================
    // Dos accesos distintos (FR-040)
    // =====================================================================================

    @Test
    @DisplayName("La salud y las métricas se sirven por un acceso distinto del de la API (005, FR-040)")
    void operationsHaveTheirOwnPort() {
        assertThat(operationsPort).as("puerto de operación").isPositive().isNotEqualTo(apiPort);
        assertThat(get(apiPort, "/api/v1/cities?query=ab").status())
                .as("la API sigue respondiendo en su acceso").isEqualTo(400);
    }

    // =====================================================================================
    // El acceso de la API no publica salud ni métricas (FR-041)
    // =====================================================================================

    static Stream<String> operationalRoutes() {
        return Stream.of("/actuator", "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
                "/actuator/metrics", "/actuator/metrics/jvm.memory.used", "/actuator/metrics/http.server.requests",
                "/actuator/metrics/chiflete.requests.busy");
    }

    @ParameterizedTest(name = "GET {0} en el acceso de la API: 404 (005, FR-041)")
    @MethodSource("operationalRoutes")
    void theApiAccessDoesNotServeOperationalRoutes(String path) {
        Response response = get(apiPort, path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertThat(response.body()).as("(005, FR-041) sin contenido de salud ni de métricas")
                .doesNotContain("\"status\":\"UP\"").doesNotContain("\"names\"").doesNotContain("\"measurements\"");
        assertThat(response.body()).as("(005, FR-028) cuerpo del contrato o ninguno")
                .satisfiesAnyOf(body -> assertThat(body).isEmpty(), body -> assertJson(INVALID_REQUEST, body));
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de la API: 404 y no 405 (005, FR-041, FR-027)")
    @MethodSource("methodsOnOperationalRoutes")
    void theApiAccessAnswersNotFoundToAnyMethodOnOperationalRoutes(String method, String path) {
        Response response = send(apiPort, method, path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
    }

    static Stream<Arguments> methodsOnOperationalRoutes() {
        return Stream.of("POST", "PUT", "DELETE", "OPTIONS").flatMap(method -> Stream
                .of("/actuator/health", "/actuator/metrics").map(path -> Arguments.of(method, path)));
    }

    // =====================================================================================
    // El acceso de operación: salud sin detalles y métricas, como antes (FR-040, FR-042)
    // =====================================================================================

    @Test
    @DisplayName("La salud responde UP sin detalles en el acceso de operación (005, FR-040, FR-042)")
    void healthIsServedWithoutDetails() {
        Response response = get(operationsPort, "/actuator/health");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertThat(response.header("content-type")).as("tipo de la respuesta").contains("json");
        // Como antes: el estado y los grupos de salud (liveness y readiness); ningún componente.
        assertJsonContains("{\"status\":\"UP\"}", response.body());
        assertThat(response.body()).as("(005, FR-042) sin detalles de los componentes")
                .doesNotContain("components").doesNotContain("details").doesNotContain("diskSpace");
    }

    @Test
    @DisplayName("La salud no da detalles aunque se pidan (005, FR-042)")
    void healthDoesNotGiveDetailsEvenIfAsked() {
        Response response = get(operationsPort, "/actuator/health?details=true", "Authorization: Zqxwvtext");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertJsonContains("{\"status\":\"UP\"}", response.body());
        assertThat(response.body()).as("(005, FR-042) sin detalles de los componentes")
                .doesNotContain("components").doesNotContain("details");
    }

    @Test
    @DisplayName("Las métricas se sirven en el acceso de operación con los nombres de antes (005, FR-040, FR-042)")
    void metricsAreServedWithTheirNames() {
        // Una petición de la API deja medida su latencia: la métrica de peticiones existe desde ahora.
        assertThat(get(apiPort, "/api/v1/cities?query=ab").status()).isEqualTo(400);

        Response response = get(operationsPort, "/actuator/metrics");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertThat(response.header("content-type")).as("tipo de la respuesta").contains("json");
        assertThat(response.body()).contains("\"names\"", "\"jvm.memory.used\"", "\"http.server.requests\"",
                "\"chiflete.requests.busy\"");
    }

    @ParameterizedTest(name = "GET /actuator/metrics/{0} en el acceso de operación: la métrica con sus medidas (005, FR-040, FR-042)")
    @ValueSource(strings = {"jvm.memory.used", "http.server.requests", "chiflete.requests.busy"})
    void aMetricIsServedWithItsMeasurements(String name) {
        assertThat(get(apiPort, "/api/v1/cities?query=ab").status()).isEqualTo(400);

        Response response = get(operationsPort, "/actuator/metrics/" + name);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertThat(response.body()).contains("\"name\":\"" + name + "\"").contains("\"measurements\"");
    }

    @Test
    @DisplayName("Una métrica que no existe es un 404 en el acceso de operación (005, FR-042, FR-027)")
    void anUnknownMetricIsNotFound() {
        Response response = get(operationsPort, "/actuator/metrics/Zqxwv.unknown");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertThat(response.body()).as("(005, FR-027) sin la ruta pedida").doesNotContain("Zqxwv");
    }

    // =====================================================================================
    // Todo lo demás, en el acceso de operación (FR-027)
    // =====================================================================================

    static Stream<String> otherRoutes() {
        return Stream.of(
                // El índice de Actuator y lo que Actuator publicaría con otra configuración.
                "/actuator", "/actuator/env", "/actuator/beans", "/actuator/loggers", "/actuator/info",
                "/actuator/prometheus", "/actuator/heapdump", "/actuator/threaddump", "/actuator/mappings",
                "/actuator/healthy", "/actuator/metricsx", "/Actuator/health", "/actuator/Health",
                // Lo que no es de Actuator.
                "/", "/nope", "/Zqxwvpath", "/error", "/favicon.ico", "/index.html",
                // La API no se publica en este acceso.
                "/api/v1/cities?query=ab", "/api/v1/current-weather?latitude=91&longitude=0",
                "/api/v1/daily-forecast?latitude=91&longitude=0", "/api/v1/nearest-city");
    }

    @ParameterizedTest(name = "GET {0} en el acceso de operación: 404 sin la ruta en el cuerpo (005, FR-027)")
    @MethodSource("otherRoutes")
    void anyOtherRouteIsNotFound(String target) {
        Response response = get(operationsPort, target);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyDoesNotEchoTheRequest(response, target);
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: 404 con cualquier método, también TRACE y OPTIONS (005, FR-027)")
    @MethodSource("everyMethodOnOtherRoutes")
    void anyOtherRouteIsNotFoundWithAnyMethod(String method, String target) {
        Response response = send(operationsPort, method, target, "Authorization: Zqxwvtext");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyDoesNotEchoTheRequest(response, target);
        assertThat(response.body()).as("(005, FR-027) TRACE no repite las cabeceras de la petición")
                .doesNotContain("Zqxwvtext");
    }

    static Stream<Arguments> everyMethodOnOtherRoutes() {
        return Stream.of("HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND")
                .flatMap(method -> Stream.of("/actuator", "/actuator/env", "/nope", "/Zqxwvpath", "/error", "/")
                        .map(path -> Arguments.of(method, path)));
    }

    @ParameterizedTest(name = "{0}: 404 aunque se pida otro formato, no 406 (005, FR-027)")
    @ValueSource(strings = {"/actuator", "/actuator/env", "/nope", "/Zqxwvpath", "/error"})
    void anyOtherRouteIsNotFoundWhateverFormatIsAsked(String path) {
        Response response = get(operationsPort, path, "Accept: text/html");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyDoesNotEchoTheRequest(response, path);
    }

    static Stream<Arguments> methodsThatThePublishedRoutesDoNotAdmit() {
        return Stream.of("POST", "PUT", "PATCH", "DELETE", "TRACE").flatMap(method -> Stream
                .of("/actuator/health", "/actuator/metrics", "/actuator/metrics/jvm.memory.used")
                .map(path -> Arguments.of(method, path)));
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: 405 (005, FR-027)")
    @MethodSource("methodsThatThePublishedRoutesDoNotAdmit")
    void aMethodThatTheRouteDoesNotAdmitIsNotAllowed(String method, String path) {
        Response response = send(operationsPort, method, path, "Authorization: Zqxwvtext");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(405);
        assertBodyDoesNotEchoTheRequest(response, path);
        assertThat(response.body()).as("(005, FR-027) TRACE no repite las cabeceras de la petición")
                .doesNotContain("Zqxwvtext");
    }

    // =====================================================================================
    // Sin interpretar contenido (FR-081)
    // =====================================================================================

    static Stream<Arguments> routesThatDoNotTakeContent() {
        return Stream.of(
                Arguments.of("GET", "/actuator/health", JSON, 200),
                Arguments.of("GET", "/actuator/metrics", FORM, 200),
                Arguments.of("POST", "/actuator/health", JSON, 405),
                Arguments.of("POST", "/actuator/metrics", FORM, 405),
                Arguments.of("PUT", "/actuator/health", FORM, 405),
                Arguments.of("PATCH", "/actuator/metrics/jvm.memory.used", FORM, 405),
                Arguments.of("DELETE", "/actuator/metrics", FORM, 405),
                Arguments.of("GET", "/actuator", JSON, 404),
                Arguments.of("POST", "/actuator", JSON, 404),
                Arguments.of("PUT", "/actuator/env", FORM, 404),
                Arguments.of("POST", "/nope", JSON, 404),
                Arguments.of("PATCH", "/Zqxwvpath", FORM, 404),
                Arguments.of("POST", "/api/v1/nearest-city", JSON, 404),
                Arguments.of("POST", "/api/v1/cities?query=cordoba", JSON, 404));
    }

    @ParameterizedTest(name = "{0} {1} con {2} declarado y no enviado: {3} en menos de 1 s (005, FR-081)")
    @MethodSource("routesThatDoNotTakeContent")
    void declaredContentIsNotAwaited(String method, String target, String contentType, int status) {
        try (RawHttp http = RawHttp.open(operationsPort)) {
            http.send(RawHttp.head(method, target, "Content-Type: " + contentType, "Content-Length: " + OFFERED));

            Response response = http.readResponse(Duration.ofSeconds(3));

            assertThat(response.elapsed()).as("tiempo hasta la respuesta, sin que llegue el contenido")
                    .isLessThan(Duration.ofSeconds(1));
            assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        }
    }

    @ParameterizedTest(name = "{0} {1} con 300 MB declarados ({2}): {3} antes de terminar y con pocos bytes aceptados (005, FR-081)")
    @MethodSource("routesThatDoNotTakeContent")
    void aHugeDeclaredContentIsNotReadNorAccumulated(String method, String target, String contentType,
            int status) {
        try (RawHttp http = RawHttp.open(operationsPort)) {
            Streamed streamed = http.stream(
                    RawHttp.head(method, target, "Content-Type: " + contentType, "Content-Length: " + OFFERED),
                    false, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertThat(streamed.response().status()).as("respuesta: %s", streamed.response().body())
                    .isEqualTo(status);
            assertThat(streamed.completed()).as("el servidor dejó de leer: no se envió todo").isFalse();
            assertThat(streamed.bytesWritten()).as("bytes que el servidor dejó entrar de 300 MB")
                    .isLessThan(BOUNDED);
        }
    }

    @ParameterizedTest(name = "{0} {1} con 300 MB por partes ({2}): {3} antes de terminar y con pocos bytes aceptados (005, FR-081)")
    @MethodSource("routesThatDoNotTakeContent")
    void aHugeChunkedContentIsNotReadNorAccumulated(String method, String target, String contentType, int status) {
        try (RawHttp http = RawHttp.open(operationsPort)) {
            Streamed streamed = http.stream(
                    RawHttp.head(method, target, "Content-Type: " + contentType, "Transfer-Encoding: chunked"),
                    true, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertThat(streamed.response().status()).as("respuesta: %s", streamed.response().body())
                    .isEqualTo(status);
            assertThat(streamed.completed()).as("el servidor dejó de leer: no se envió todo").isFalse();
            assertThat(streamed.bytesWritten()).as("bytes que el servidor dejó entrar de 300 MB")
                    .isLessThan(BOUNDED);
        }
    }

    // =====================================================================================
    // Sin cabeceras que identifiquen el producto (FR-037)
    // =====================================================================================

    /** Una respuesta de cada clase que produce el acceso de operación: correctas, 404 y 405. */
    static Stream<Arguments> everyKindOfOperationsResponse() {
        return Stream.of(
                Arguments.of("GET", "/actuator/health", 200),
                Arguments.of("HEAD", "/actuator/health", 200),
                Arguments.of("GET", "/actuator/metrics", 200),
                Arguments.of("GET", "/actuator/metrics/jvm.memory.used", 200),
                Arguments.of("GET", "/actuator/metrics/Zqxwv.unknown", 404),
                Arguments.of("GET", "/actuator", 404),
                Arguments.of("GET", "/actuator/env", 404),
                Arguments.of("GET", "/nope", 404),
                Arguments.of("POST", "/nope", 404),
                Arguments.of("TRACE", "/nope", 404),
                Arguments.of("POST", "/actuator/health", 405),
                Arguments.of("DELETE", "/actuator/metrics", 405),
                Arguments.of("TRACE", "/actuator/health", 405));
    }

    @ParameterizedTest(name = "{0} {1} ({2}): la respuesta no lleva cabeceras de producto (005, FR-037)")
    @MethodSource("everyKindOfOperationsResponse")
    void noResponseCarriesProductHeaders(String method, String path, int status) {
        Response response = send(operationsPort, method, path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        assertThat(response.headers().keySet()).as("(005, FR-037) cabeceras de la respuesta %s %s", method, path)
                .doesNotContainAnyElementsOf(PRODUCT_HEADERS);
        // El tipo de contenido de Actuator es un tipo de medio que la plataforma necesita para funcionar
        // (FR-037, última frase): no se mira. Las demás cabeceras no nombran plataformas.
        response.headers().forEach((name, value) -> {
            if (!name.equals("content-type")) {
                assertThat(value).as("(005, FR-037) valor de la cabecera %s en %s %s", name, method, path)
                        .doesNotContainPattern(PRODUCT_NAMES);
            }
        });
    }

    // =====================================================================================
    // El no guardar es de la API, no de la operación (FR-071)
    // =====================================================================================

    static Stream<Arguments> operationsResponsesOutsideTheApi() {
        return Stream.of(
                Arguments.of("GET", "/actuator/health", 200),
                Arguments.of("GET", "/actuator/metrics", 200),
                Arguments.of("GET", "/actuator/metrics/jvm.memory.used", 200),
                Arguments.of("GET", "/nope", 404),
                Arguments.of("GET", "/actuator/metrics/Zqxwv.unknown", 404));
    }

    @ParameterizedTest(name = "{0} {1} ({2}) en el acceso de operación: sin Cache-Control: no-store (005, FR-071)")
    @MethodSource("operationsResponsesOutsideTheApi")
    @DisplayName("Solo las respuestas de la API llevan Cache-Control: no-store; las de operación no (005, FR-071)")
    void operationsResponsesDoNotCarryNoStore(String method, String path, int status) {
        Response response = send(operationsPort, method, path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        assertThat(response.headerAll("cache-control")).as("(005, FR-071) Cache-Control de %s %s", method, path)
                .noneMatch(value -> value.toLowerCase(java.util.Locale.ROOT).contains("no-store"));
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** El cuerpo de un 404 o 405 no repite la ruta pedida ni nada de lo que envió el cliente. */
    private static void assertBodyDoesNotEchoTheRequest(Response response, String target) {
        String body = response.body();
        String path = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
        assertThat(body).as("(005, FR-027) el cuerpo no repite la ruta pedida").doesNotContain(path);
        assertThat(body).as("(005, FR-027) el cuerpo no repite lo que envió el cliente").doesNotContain("Zqxwv");
    }

    private static void assertJson(String expected, String actual) {
        try {
            JSONAssert.assertEquals(expected, actual, true);
        } catch (Exception | AssertionError e) {
            throw new AssertionError("Cuerpo esperado " + expected + " pero fue '" + actual + "'", e);
        }
    }

    /** El cuerpo lleva al menos lo esperado (puede traer más, como los grupos de salud); lo que sobra se comprueba aparte. */
    private static void assertJsonContains(String expected, String actual) {
        try {
            JSONAssert.assertEquals(expected, actual, false);
        } catch (Exception | AssertionError e) {
            throw new AssertionError("Cuerpo esperado con " + expected + " pero fue '" + actual + "'", e);
        }
    }

    private static Response get(int port, String target, String... headers) {
        return send(port, "GET", target, headers);
    }

    /** Petición sin contenido; la respuesta a HEAD no lleva cuerpo. */
    private static Response send(int port, String method, String target, String... headers) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head(method, target, headers));
            return http.readResponse(Duration.ofSeconds(10), method.equals("HEAD"));
        }
    }
}
