package ar.chiflete.weather.adapter.in.web;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.atlassian.oai.validator.report.ValidationReport;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.RawHttp;
import ar.chiflete.weather.support.RawHttp.Response;
import ar.chiflete.weather.support.RawHttp.Streamed;
import ar.chiflete.weather.support.SimulatedProviders;

/**
 * Peticiones que el servicio no espera (005, US3), contra el servidor HTTP real y con sockets: es lo
 * único que ve un cliente que manda una ruta, un método, una codificación o un contenido que no
 * corresponden. Cada fila de cada tabla se rechaza con el estado del contrato, sin llamadas a
 * proveedores (FR-026), con el cuerpo {@code INVALID_REQUEST} o ninguno (FR-028) y sin que el servidor
 * lo registre como un fallo propio ni escriba lo que el cliente envió (FR-030, SC-006): lo comprueba
 * {@link #nothingIsLoggedAsAFailure}, que se ejecuta tras cada fila.
 *
 * <p>Los textos, coordenadas y rutas de las filas rechazadas que empiezan por {@code Zqxwv} o valen
 * {@code 91.7777} no se usan en ninguna petición correcta: si aparecen en el registro, vienen de una
 * petición rechazada.
 *
 * <p>Los topes se fijan bajos para comprobar que el rechazo se decide antes que la saturación y no
 * consume (FR-080).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "chiflete.limits.open-meteo.per-minute=5",
        "chiflete.limits.geonames.per-hour=12"})
@Import(MutableClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class UnexpectedRequestsContractTest {

    private static final String CONTRACT = "../contract/openapi.yaml";
    private static final String CITIES = "/api/v1/cities";
    private static final String WEATHER = "/api/v1/current-weather";
    private static final String FORECAST = "/api/v1/daily-forecast";
    private static final String NEAREST = "/api/v1/nearest-city";
    private static final String JSON = "application/json";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String INVALID_REQUEST = "{\"code\":\"INVALID_REQUEST\"}";
    private static final String LOCATION = "{\"latitude\":-31.42,\"longitude\":-64.18}";
    private static final String COORDINATES = "latitude=-31.42&longitude=-64.18";
    private static final long MEGABYTE = 1024L * 1024;
    private static final long OFFERED = 300 * MEGABYTE;
    /** Lo que puede haber entregado el cliente cuando el servidor corta (como en {@code BoundedContentContractTest}). */
    private static final long BOUNDED = 64 * MEGABYTE;
    private static final Duration RESPONSE_WAIT = Duration.ofSeconds(10);
    private static final Duration CUT_GRACE = Duration.ofSeconds(5);

    /** Lo que no puede aparecer en el registro: solo lo llevan peticiones rechazadas. */
    private static final List<String> NEVER_LOGGED = List.of("Zqxwvtext", "Zqxwvpath", "Zqxwvbody", "91.7777");
    /** Nivel de error del registro ECS, anidado ({@code "log":{"level":...}}) o plano ({@code "log.level":...}). */
    private static final Pattern ERROR_LEVEL = Pattern.compile("\"(log\\.)?level\"\\s*:\\s*\"(ERROR|FATAL)\"",
            Pattern.CASE_INSENSITIVE);

    private static final OpenApiInteractionValidator VALIDATOR = OpenApiInteractionValidator.createFor(CONTRACT)
            .build();

    private static SimulatedProviders providers;
    private static boolean warm;

    @LocalServerPort
    int port;

    @Autowired
    MutableClock clock;

    private CapturedOutput log;

    @BeforeAll
    static void startProviders() {
        providers = new SimulatedProviders();
    }

    @AfterAll
    static void stopProviders() {
        providers.close();
    }

    @DynamicPropertySource
    static void providerUrls(DynamicPropertyRegistry properties) {
        providers.register(properties, "usuario-de-prueba");
    }

    @BeforeEach
    void isolateFromOtherTests(CapturedOutput output) {
        log = output;
        // Más de 24 h: ningún consumo ni pausa de las pruebas anteriores sigue vigente.
        clock.advance(Duration.ofHours(25));
        providers.useClock(clock);
        if (!warm) {
            // La primera petición paga el arranque de las clases: no se mide.
            assertThat(call("GET", CITIES + "?query=cordoba").status()).isEqualTo(200);
            clock.advance(Duration.ofHours(25));
            warm = true;
        }
        providers.reset();
    }

    /** FR-030, SC-006: ninguna fila deja un registro de error ni escribe lo que el cliente envió. */
    @AfterEach
    void nothingIsLoggedAsAFailure() {
        String everything = log.getAll();
        assertThat(ERROR_LEVEL.matcher(everything).find())
                .as("(005, FR-030) la petición del cliente no se registra como error").isFalse();
        for (String data : NEVER_LOGGED) {
            assertThat(everything).as("(005, FR-053) el registro no lleva lo que envió el cliente").doesNotContain(data);
        }
    }

    // =====================================================================================
    // Coordenadas de la consulta (FR-023)
    // =====================================================================================

    static Stream<Arguments> invalidCoordinates() {
        // Valores inválidos para cualquiera de las dos coordenadas (los de rango, por separado).
        List<String> badValues = List.of("", "1000", "-1000",
                "1e1", "1E1", "1e+1", "1.5e1", "-1.5E-1", "%201.5", "1.5%20", "1%202", "+1.5", "1.5d", "1.5f",
                "0x10", "0x1p3", "NaN", "Infinity", "-Infinity", ".5", "5.", ".", "-.5", "-", "%2B", "--1",
                "1.2.3", "1,5", "1_0", "abc", "%2B%2B1");
        return Stream.of(WEATHER, FORECAST).flatMap(path -> Stream.of("latitude", "longitude").flatMap(name -> {
            String other = name.equals("latitude") ? "longitude=-64.18" : "latitude=-31.42";
            return badValues.stream().map(value -> Arguments.of(path, name, value, other));
        }));
    }

    @ParameterizedTest(name = "{0}: {1}={2} se rechaza con 400 y ningún proveedor recibe llamadas (005, FR-023, FR-026, FR-028)")
    @MethodSource("invalidCoordinates")
    void aBadCoordinateIsRejected(String path, String name, String value, String other) {
        Response response = call("GET", path + "?" + name + "=" + value + "&" + other);

        assertRejected(response, 400, "GET", path);
    }

    static Stream<Arguments> outOfRangeCoordinates() {
        List<String> latitudes = List.of("90.0001", "-90.0001", "91", "-91", "91.7777", "180", "-180", "99999999999999999999");
        List<String> longitudes = List.of("180.0001", "-180.0001", "181", "-181", "360", "99999999999999999999");
        return Stream.of(WEATHER, FORECAST).flatMap(path -> Stream.concat(
                latitudes.stream().map(value -> Arguments.of(path, "latitude=" + value + "&longitude=-64.18", value)),
                longitudes.stream().map(value -> Arguments.of(path, "latitude=-31.42&longitude=" + value, value))));
    }

    @ParameterizedTest(name = "{0}?{1}: fuera de rango, 400 (005, FR-023, FR-026, FR-028)")
    @MethodSource("outOfRangeCoordinates")
    void aCoordinateOutOfRangeIsRejected(String path, String query, String value) {
        assertRejected(call("GET", path + "?" + query), 400, "GET", path);
    }

    @ParameterizedTest(name = "{0}: sin {1}, 400 (005, FR-023, FR-026)")
    @MethodSource("missingCoordinate")
    void aMissingCoordinateIsRejected(String path, String query) {
        assertRejected(call("GET", path + query), 400, "GET", path);
    }

    static Stream<Arguments> missingCoordinate() {
        return Stream.of(WEATHER, FORECAST).flatMap(path -> Stream.of(
                Arguments.of(path, ""),
                Arguments.of(path, "?latitude=-31.42"),
                Arguments.of(path, "?longitude=-64.18"),
                Arguments.of(path, "?lat=-31.42&lon=-64.18")));
    }

    static Stream<Arguments> validCoordinates() {
        return Stream.of(WEATHER, FORECAST).flatMap(path -> Stream.of(
                Arguments.of(path, "latitude=%2B1.5&longitude=-64.18", "el signo se codifica como %2B"),
                Arguments.of(path, "latitude=-31.42&longitude=%2B64.18", "el signo de la longitud"),
                Arguments.of(path, "latitude=0&longitude=0", "el cero no es un dato ausente"),
                Arguments.of(path, "latitude=90&longitude=180", "los extremos positivos"),
                Arguments.of(path, "latitude=-90&longitude=-180", "los extremos negativos"),
                Arguments.of(path, "latitude=-31.4135&longitude=-64.18105", "un valor corriente")));
    }

    @ParameterizedTest(name = "{0}?{1} ({2}): se acepta (005, FR-023)")
    @MethodSource("validCoordinates")
    void aValidCoordinateIsAccepted(String path, String query, String why) {
        Response response = call("GET", path + "?" + query);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertConforms(response, path, Request.Method.GET);
    }

    // =====================================================================================
    // Posición de inicio y cantidad de la búsqueda (FR-024)
    // =====================================================================================

    @ParameterizedTest(name = "offset={0}: 400 y ningún proveedor recibe llamadas (005, FR-024, FR-026, FR-028)")
    @ValueSource(strings = {"", "-1", "-0", "100", "101", "99999999999999999999", "2147483647", "2147483648",
            "-2147483649", "1.5", "abc", "1e1", "0x1", "%201", "1%20", "+1", "%2B%2B1", "Zqxwvtext"})
    void anInvalidStartPositionIsRejected(String offset) {
        assertRejected(call("GET", CITIES + "?query=cordoba&offset=" + offset), 400, "GET", CITIES);
    }

    @ParameterizedTest(name = "limit={0}: 400 y ningún proveedor recibe llamadas (005, FR-024, FR-026, FR-028)")
    @ValueSource(strings = {"", "0", "21", "-1", "1.5", "abc", "1e1", "99999999999999999999", "%201"})
    void anInvalidCountIsRejected(String limit) {
        assertRejected(call("GET", CITIES + "?query=cordoba&limit=" + limit), 400, "GET", CITIES);
    }

    @ParameterizedTest(name = "búsqueda {0}: 400 y ningún proveedor recibe llamadas (005, FR-024, FR-026)")
    @ValueSource(strings = {"", "?offset=0", "?query=", "?query=ab", "?query=%20%20%20", "?query=Zq&offset=100"})
    void anInvalidSearchIsRejected(String query) {
        assertRejected(call("GET", CITIES + query), 400, "GET", CITIES);
    }

    @ParameterizedTest(name = "{0}: se acepta (005, FR-024)")
    @ValueSource(strings = {"query=cordoba", "query=cordoba&offset=0", "query=cordoba&offset=5&limit=5",
            "query=cordoba&offset=99&limit=1", "query=cordoba&offset=0&limit=20", "query=cordoba&limit=1"})
    void aValidSearchIsAccepted(String query) {
        Response response = call("GET", CITIES + "?" + query);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertConforms(response, CITIES, Request.Method.GET);
    }

    // =====================================================================================
    // Contenido de la operación de ubicación (FR-025)
    // =====================================================================================

    static Stream<String> invalidLocations() {
        return Stream.of(
                // Valores JSON que no son un objeto.
                "null", "[]", "[1,2]", "[-31.42,-64.18]", "\"texto\"", "\"Zqxwvbody\"", "42", "true",
                // Objetos sin las dos coordenadas o con otra forma.
                "{}", "{\"latitude\":-31.42}", "{\"longitude\":-64.18}", "{\"lat\":-31.42,\"lon\":-64.18}",
                "{\"latitude\":null,\"longitude\":-64.18}", "{\"latitude\":-31.42,\"longitude\":null}",
                "{\"latitude\":[1],\"longitude\":{}}", "{\"latitude\":true,\"longitude\":false}",
                "{\"location\":{\"latitude\":-31.42,\"longitude\":-64.18}}",
                // Números como texto.
                "{\"latitude\":\"-31.42\",\"longitude\":\"-64.18\"}", "{\"latitude\":\"Zqxwvbody\",\"longitude\":-64.18}",
                "{\"latitude\":-31.42,\"longitude\":\"-64.18\"}", "{\"latitude\":\"\",\"longitude\":\"\"}",
                // Fuera de rango, también con exponente.
                "{\"latitude\":91.7777,\"longitude\":-64.18}", "{\"latitude\":-90.0001,\"longitude\":0}",
                "{\"latitude\":91,\"longitude\":0}", "{\"latitude\":0,\"longitude\":180.0001}",
                "{\"latitude\":0,\"longitude\":-181}", "{\"latitude\":9.1e1,\"longitude\":0}",
                "{\"latitude\":0,\"longitude\":1.81e2}", "{\"latitude\":1e400,\"longitude\":0}",
                "{\"latitude\":-1e400,\"longitude\":0}",
                // JSON ilegible.
                "{\"latitude\":", "{\"latitude\":-31.42,\"longitude\":-64.18", "{latitude:-31.42,longitude:-64.18}",
                "{'latitude':-31.42,'longitude':-64.18}", "{\"latitude\":01,\"longitude\":0}",
                "{\"latitude\":NaN,\"longitude\":0}", "{\"latitude\":-31.42,,\"longitude\":-64.18}",
                "Zqxwvbody", "{", "}", "   ");
    }

    @ParameterizedTest(name = "contenido {0}: 400 y ningún proveedor recibe llamadas (005, FR-025, FR-026, FR-028)")
    @MethodSource("invalidLocations")
    void anInvalidLocationIsRejected(String content) {
        Response response = callWith("POST", NEAREST, JSON, content.getBytes(StandardCharsets.UTF_8));

        assertRejected(response, 400, "POST", NEAREST);
    }

    @Test
    @DisplayName("Un contenido vacío (tamaño 0) y uno que no es UTF-8 válido se rechazan con 400 (005, FR-025, FR-026, FR-028)")
    void anEmptyOrUndecodableContentIsRejected() {
        assertRejected(callWith("POST", NEAREST, JSON, new byte[0]), 400, "POST", NEAREST);
        byte[] notUtf8 = new byte[] {'{', '"', 'l', '"', ':', (byte) 0xFF, (byte) 0xFE, '}'};
        assertRejected(callWith("POST", NEAREST, JSON, notUtf8), 400, "POST", NEAREST);
    }

    static Stream<String> validLocations() {
        return Stream.of(
                LOCATION,
                "{\"latitude\":-3.142e1,\"longitude\":-6.418E1}",
                "{\"latitude\":-31.42e0,\"longitude\":-64.18E+0}",
                "{\"latitude\":-31,\"longitude\":-64}",
                "{\"latitude\":1e1,\"longitude\":1e1}",
                "{\"latitude\":0,\"longitude\":0}",
                "{\"latitude\":90,\"longitude\":180}", "{\"latitude\":-90,\"longitude\":-180}",
                "{\"latitude\":9e1,\"longitude\":1.8e2}",
                "{ \"longitude\" : -64.18 , \"latitude\" : -31.42 }");
    }

    @ParameterizedTest(name = "contenido {0}: se acepta (005, FR-025)")
    @MethodSource("validLocations")
    void aValidLocationInAnyJsonNumberFormIsAccepted(String content) {
        Response response = callWith("POST", NEAREST, JSON, content.getBytes(StandardCharsets.UTF_8));

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertConforms(response, NEAREST, Request.Method.POST);
    }

    // =====================================================================================
    // Métodos (FR-027, FR-028)
    // =====================================================================================

    static Stream<Arguments> publishedRoutes() {
        return Stream.of(
                Arguments.of(CITIES, "?query=cordoba", Set.of("GET", "HEAD", "OPTIONS")),
                Arguments.of(WEATHER, "?" + COORDINATES, Set.of("GET", "HEAD", "OPTIONS")),
                Arguments.of(FORECAST, "?" + COORDINATES, Set.of("GET", "HEAD", "OPTIONS")),
                Arguments.of(NEAREST, "", Set.of("POST", "OPTIONS")));
    }

    @ParameterizedTest(name = "OPTIONS {0}: 200 con Allow {2} (005, FR-027)")
    @MethodSource("publishedRoutes")
    void optionsAnswersWithTheRealAllow(String path, String query, Set<String> allowed) {
        Response response = call("OPTIONS", path + query);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertThat(allowedOf(response)).as("cabecera Allow").isEqualTo(allowed);
        assertNoProviderCalls();
    }

    static Stream<Arguments> getRoutes() {
        return publishedRoutes().filter(arguments -> !arguments.get()[0].equals(NEAREST));
    }

    @ParameterizedTest(name = "HEAD {0}: responde como GET, sin cuerpo (005, FR-027, FR-028)")
    @MethodSource("getRoutes")
    void headIsAnsweredLikeGet(String path, String query, Set<String> allowed) {
        Response head = call("HEAD", path + query);
        Response get = call("GET", path + query);

        assertThat(head.status()).as("HEAD").isEqualTo(200);
        assertThat(get.status()).as("GET").isEqualTo(200);
        assertThat(head.body()).as("HEAD no lleva cuerpo").isEmpty();
        assertThat(head.header("content-type")).isEqualTo(get.header("content-type"));
        assertThat(get.body()).isNotEmpty();
    }

    @ParameterizedTest(name = "HEAD {0} con parámetros incorrectos: 400 sin cuerpo (005, FR-023, FR-027, FR-028)")
    @ValueSource(strings = {CITIES + "?query=ab", WEATHER + "?latitude=1e1&longitude=0",
            FORECAST + "?latitude=0", CITIES + "?query=cordoba&x=%ZZ"})
    void headWithAnInvalidQueryIsRejectedWithoutBody(String target) {
        Response response = call("HEAD", target);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).isEmpty();
        assertNoProviderCalls();
    }

    static Stream<Arguments> unsupportedMethods() {
        List<Arguments> rows = new java.util.ArrayList<>();
        for (String method : List.of("POST", "PUT", "PATCH", "DELETE", "TRACE")) {
            rows.add(Arguments.of(method, CITIES + "?query=cordoba"));
            rows.add(Arguments.of(method, WEATHER + "?" + COORDINATES));
            rows.add(Arguments.of(method, FORECAST + "?" + COORDINATES));
        }
        for (String method : List.of("GET", "HEAD", "PUT", "PATCH", "DELETE", "TRACE")) {
            rows.add(Arguments.of(method, NEAREST));
        }
        return rows.stream();
    }

    @ParameterizedTest(name = "{0} {1}: 405, sin 5xx ni registro de error, y ningún proveedor recibe llamadas (005, FR-027, FR-026, FR-028, SC-006)")
    @MethodSource("unsupportedMethods")
    void anUnsupportedMethodIsRejectedWith405(String method, String target) {
        Response response = call(method, target);

        if (method.equals("TRACE")) {
            assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(405);
            assertBodyIsContractOrNone(response, method);
            assertNoProviderCalls();
        } else {
            assertRejected(response, 405, method, target);
        }
    }

    @ParameterizedTest(name = "{0} {1}: 405 aunque se pida otro formato de respuesta (005, FR-027, FR-028, FR-080)")
    @MethodSource("unsupportedMethods")
    void anUnsupportedMethodWithAnotherFormatIsStill405(String method, String target) {
        Response response = call(method, target, "Accept: text/html");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(405);
        assertBodyIsContractOrNone(response, method);
        assertNoProviderCalls();
    }

    @ParameterizedTest(name = "{0} en una ruta publicada: 405 (005, FR-027, FR-028)")
    @ValueSource(strings = {"PROPFIND", "LOCK", "LINK", "SEARCH", "REPORT"})
    void anyOtherRegisteredMethodIsRejectedWith405(String method) {
        for (String target : List.of(CITIES + "?query=cordoba", WEATHER + "?" + COORDINATES, NEAREST)) {
            Response response = call(method, target);

            assertThat(response.status()).as("%s %s: %s", method, target, response.body()).isEqualTo(405);
            assertBodyIsContractOrNone(response, method);
        }
        assertNoProviderCalls();
    }

    // =====================================================================================
    // Rutas (FR-027, FR-028)
    // =====================================================================================

    static Stream<String> unpublishedRoutes() {
        return Stream.of("/", "/nope", "/Zqxwvpath", "/api", "/api/", "/api/v1", "/api/v1/", "/api/v1/unknown",
                "/api/v1/cities/", "/api/v1/cities/1", "/api/v1/current-weather/extra", "/api/v1/nearest-city/",
                "/api/v2/cities", "/api/cities", "/error", "/actuator/env", "/actuator/beans", "/actuator/loggers",
                "/favicon.ico", "/index.html", "/static/app.js", "/v1/cities");
    }

    @ParameterizedTest(name = "GET {0}: 404 con el cuerpo del contrato (005, FR-027, FR-028)")
    @MethodSource("unpublishedRoutes")
    void anUnpublishedRouteIsNotFound(String path) {
        Response response = call("GET", path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyIsContractOrNone(response, "GET");
        assertNoProviderCalls();
    }

    static Stream<Arguments> everyMethodOnUnpublishedRoutes() {
        List<Arguments> rows = new java.util.ArrayList<>();
        for (String method : List.of("HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND")) {
            for (String path : List.of("/nope", "/Zqxwvpath", "/api/v1/unknown", "/api/v1/cities/", "/error",
                    "/actuator/env", "/")) {
                rows.add(Arguments.of(method, path));
            }
        }
        return rows.stream();
    }

    @ParameterizedTest(name = "{0} {1}: 404 con cualquier método, incluido OPTIONS (005, FR-027, FR-028, FR-080)")
    @MethodSource("everyMethodOnUnpublishedRoutes")
    void anUnpublishedRouteIsNotFoundWithAnyMethod(String method, String path) {
        Response response = call(method, path);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyIsContractOrNone(response, method);
        assertNoProviderCalls();
    }

    @ParameterizedTest(name = "{0}: 404 aunque se pida otro formato, no 406 (005, FR-027, FR-028, FR-080)")
    @ValueSource(strings = {"/nope", "/Zqxwvpath", "/api/v1/cities/", "/actuator/env", "/error"})
    void anUnpublishedRouteIsNotFoundWhateverFormatIsAsked(String path) {
        Response response = call("GET", path, "Accept: text/html");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyIsContractOrNone(response, "GET");
        assertNoProviderCalls();
    }

    // =====================================================================================
    // Formato de la respuesta (FR-027)
    // =====================================================================================

    static Stream<Arguments> notAcceptable() {
        return Stream.of(
                Arguments.of("GET", CITIES + "?query=cordoba", "Accept: text/html"),
                Arguments.of("GET", CITIES + "?query=cordoba", "Accept: application/xml"),
                Arguments.of("GET", WEATHER + "?" + COORDINATES, "Accept: text/plain"),
                Arguments.of("GET", FORECAST + "?" + COORDINATES, "Accept: image/png"));
    }

    @ParameterizedTest(name = "{0} {1} con {2}: 406 sin cuerpo y ningún proveedor recibe llamadas (005, FR-027, FR-028, FR-026)")
    @MethodSource("notAcceptable")
    void aFormatNotOfferedIsNotAcceptable(String method, String target, String accept) {
        Response response = call(method, target, accept);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(406);
        assertThat(response.body()).as("el 406 no lleva cuerpo").isEmpty();
        assertNoProviderCalls();
    }

    @Test
    @DisplayName("La operación de ubicación con un formato de respuesta no ofrecido: 406 sin cuerpo (005, FR-027, FR-028)")
    void theLocationOperationIsNotAcceptableToo() {
        Response response = callWith("POST", NEAREST, JSON, LOCATION.getBytes(StandardCharsets.UTF_8),
                "Accept: text/html");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(406);
        assertThat(response.body()).isEmpty();
        assertNoProviderCalls();
    }

    @ParameterizedTest(name = "Accept: {0}: se atiende con normalidad (005, FR-027)")
    @ValueSource(strings = {"application/json", "*/*", "application/*", "text/html, application/json;q=0.9",
            "application/json, text/plain, */*", "application/json;charset=UTF-8"})
    void anOfferedFormatIsServed(String accept) {
        Response response = call("GET", CITIES + "?query=cordoba", "Accept: " + accept);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertConforms(response, CITIES, Request.Method.GET);
    }

    // =====================================================================================
    // Codificación de la consulta (FR-079)
    // =====================================================================================

    static Stream<String> invalidEncodings() {
        return Stream.of("%ZZ", "%", "%A", "%G1", "%C3%28", "%FF", "%C0%AF", "%ED%A0%80", "%80", "%E0%80%80", "%F8%88%80%80%80");
    }

    /** Las cuatro operaciones, cada una con una consulta correcta a la que se le añade un parámetro mal codificado. */
    static Stream<Arguments> operationsWithAnEncoding() {
        return invalidEncodings().flatMap(bad -> Stream.of(
                Arguments.of("GET", CITIES, "query=cordoba&x=" + bad),
                Arguments.of("GET", WEATHER, COORDINATES + "&x=" + bad),
                Arguments.of("GET", FORECAST, COORDINATES + "&x=" + bad),
                Arguments.of("POST", NEAREST, "x=" + bad)));
    }

    @ParameterizedTest(name = "{0} {1}?{2}: codificación no válida, 400 y ningún proveedor recibe llamadas (005, FR-079, FR-026, FR-028)")
    @MethodSource("operationsWithAnEncoding")
    void anInvalidEncodingInAnUnusedParameterIsRejected(String method, String path, String query) {
        Response response = method.equals("POST")
                ? callWith("POST", path + "?" + query, JSON, LOCATION.getBytes(StandardCharsets.UTF_8))
                : call(method, path + "?" + query);

        assertRejected(response, 400, method, path);
    }

    static Stream<Arguments> encodingsInUsedParameters() {
        return Stream.of("%ZZ", "%C3%28", "%FF", "%").flatMap(bad -> Stream.of(
                Arguments.of(CITIES + "?query=" + bad),
                Arguments.of(CITIES + "?query=cordoba&offset=" + bad),
                Arguments.of(CITIES + "?" + bad + "=1&query=cordoba"),
                Arguments.of(WEATHER + "?latitude=" + bad + "&longitude=-64.18"),
                Arguments.of(WEATHER + "?latitude=-31.42&longitude=" + bad),
                Arguments.of(FORECAST + "?latitude=" + bad + "&longitude=-64.18"),
                Arguments.of(FORECAST + "?" + COORDINATES + "&" + bad + "=1")));
    }

    @ParameterizedTest(name = "GET {0}: codificación no válida, 400 (005, FR-079, FR-026, FR-028)")
    @MethodSource("encodingsInUsedParameters")
    void anInvalidEncodingInAUsedParameterIsRejected(String target) {
        assertRejected(call("GET", target), 400, "GET", target.substring(0, target.indexOf('?')));
    }

    @ParameterizedTest(name = "{0}: la codificación válida no se confunde con una no válida (005, FR-079)")
    @ValueSource(strings = {CITIES + "?query=C%C3%B3rdoba", CITIES + "?query=San+Juan", CITIES + "?query=cordoba&x=%C3%B3",
            CITIES + "?query=cordoba&x=%7E%2B%25", CITIES + "?query=%E2%82%AC%E2%82%AC%E2%82%AC", WEATHER + "?latitude=%2D31.42&longitude=-64.18",
            FORECAST + "?" + COORDINATES + "&x=%F0%9F%99%82"})
    void aValidEncodingIsAccepted(String target) {
        Response response = call("GET", target);

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
    }

    // =====================================================================================
    // Varios motivos a la vez: 404, 405, 415, 406, 413, 400 y 503 (FR-080)
    // =====================================================================================

    @Test
    @DisplayName("Ruta no publicada con método, tipo, formato, tamaño y consulta incorrectos: 404 (005, FR-080)")
    void notFoundComesFirst() {
        Response response = callWith("POST", "/Zqxwvpath?x=%ZZ", "text/plain", new byte[2000], "Accept: text/html");

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(404);
        assertBodyIsContractOrNone(response, "POST");
        assertNoProviderCalls();
    }

    @Test
    @DisplayName("Método no admitido con tipo, formato, tamaño y consulta incorrectos: 405 (005, FR-080)")
    void methodNotAllowedComesBeforeTheRest() {
        for (String[] row : new String[][] {
                {"PUT", CITIES + "?query=%ZZ"}, {"DELETE", WEATHER + "?latitude=zz"}, {"PATCH", FORECAST + "?x=%ZZ"},
                {"PUT", NEAREST + "?x=%ZZ"}, {"GET", NEAREST + "?x=%ZZ"}}) {
            Response response = callWith(row[0], row[1], "text/plain", new byte[2000], "Accept: text/html");

            assertThat(response.status()).as("%s %s: %s", row[0], row[1], response.body()).isEqualTo(405);
            assertBodyIsContractOrNone(response, row[0]);
        }
        assertNoProviderCalls();
    }

    @Test
    @DisplayName("Tipo no admitido con formato, tamaño declarado y consulta incorrectos: 415, sin esperar el contenido (005, FR-022, FR-080)")
    void unsupportedMediaTypeComesBeforeTheRest() {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", NEAREST + "?x=%ZZ", "Content-Type: text/plain", "Accept: text/html",
                    "Content-Length: 2000"));

            Response response = http.readResponse(Duration.ofSeconds(2));

            assertThat(response.elapsed()).isLessThan(Duration.ofSeconds(1));
            assertRejected(response, 415, "POST", NEAREST);
        }
    }

    @Test
    @DisplayName("Formato no ofrecido con tamaño declarado y consulta incorrectos: 406, sin esperar el contenido (005, FR-027, FR-080)")
    void notAcceptableComesBeforeOversize() {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", NEAREST + "?x=%ZZ", "Content-Type: " + JSON, "Accept: text/html",
                    "Content-Length: 2000"));

            Response response = http.readResponse(Duration.ofSeconds(2));

            assertThat(response.elapsed()).isLessThan(Duration.ofSeconds(1));
            assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(406);
            assertThat(response.body()).isEmpty();
        }
        assertNoProviderCalls();
    }

    @Test
    @DisplayName("Más de 1024 bytes por partes con una consulta mal codificada: 413 (005, FR-020, FR-079, FR-080)")
    void oversizeComesBeforeAnInvalidEncoding() {
        byte[] content = (LOCATION + " ".repeat(1100)).getBytes(StandardCharsets.UTF_8);
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", NEAREST + "?x=%ZZ", "Content-Type: " + JSON, "Transfer-Encoding: chunked"));
            int cut = content.length / 2;
            for (int[] piece : new int[][] {{0, cut}, {cut, content.length}}) {
                http.send(Integer.toHexString(piece[1] - piece[0]) + "\r\n");
                http.send(Arrays.copyOfRange(content, piece[0], piece[1]));
                http.send("\r\n");
            }
            http.send("0\r\n\r\n");

            assertRejected(http.readResponse(Duration.ofSeconds(10)), 413, "POST", NEAREST);
        }
    }

    @Test
    @DisplayName("Más de 1024 bytes declarados con una consulta mal codificada y un JSON ilegible: 413 (005, FR-020, FR-079, FR-080)")
    void declaredOversizeComesBeforeAnInvalidEncoding() {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", NEAREST + "?x=%ZZ", "Content-Type: " + JSON, "Content-Length: 5000"));

            assertRejected(http.readResponse(Duration.ofSeconds(2)), 413, "POST", NEAREST);
        }
    }

    @Test
    @DisplayName("Consulta mal codificada con un contenido pequeño, o ilegible, o ausente: 400 (005, FR-079, FR-080)")
    void invalidEncodingAndInvalidContentAreBothBadRequests() {
        assertRejected(callWith("POST", NEAREST + "?x=%ZZ", JSON, LOCATION.getBytes(StandardCharsets.UTF_8)), 400,
                "POST", NEAREST);
        assertRejected(callWith("POST", NEAREST + "?x=%ZZ", JSON, "{\"latitude\":".getBytes(StandardCharsets.UTF_8)),
                400, "POST", NEAREST);
        assertRejected(callWith("POST", NEAREST + "?x=%ZZ", JSON, new byte[0]), 400, "POST", NEAREST);
    }

    @Test
    @DisplayName("Formato no ofrecido con parámetros incorrectos: 406 antes que 400 (005, FR-027, FR-080)")
    void notAcceptableComesBeforeBadParameters() {
        for (String target : List.of(CITIES, CITIES + "?query=%ZZ", WEATHER + "?latitude=1e1", FORECAST + "?x=%ZZ")) {
            Response response = call("GET", target, "Accept: text/html");

            assertThat(response.status()).as("%s: %s", target, response.body()).isEqualTo(406);
            assertThat(response.body()).isEmpty();
        }
        assertNoProviderCalls();
    }

    @Test
    @DisplayName("Los rechazos prevalecen sobre la saturación, y una petición inválida no consume el tope (005, FR-080, FR-026)")
    void everyRejectionComesBeforeBusy() {
        // Se agota el tope de Open-Meteo (5 por minuto) con cinco ciudades distintas.
        for (int i = 1; i <= 5; i++) {
            Response ok = call("GET", WEATHER + "?latitude=" + i + ".5&longitude=" + i + ".5");
            assertThat(ok.status()).as("la llamada %d cabe en el tope: %s", i, ok.body()).isEqualTo(200);
        }
        Response busy = call("GET", WEATHER + "?latitude=7.5&longitude=7.5");
        assertThat(busy.status()).isEqualTo(503);
        assertJson("{\"code\":\"SERVICE_BUSY\"}", busy.body());
        providers.reset();

        // Con el servicio saturado, cada rechazo sigue siendo el suyo.
        assertRejected(call("GET", WEATHER + "?latitude=1e1&longitude=1"), 400, "GET", WEATHER);
        assertRejected(call("GET", FORECAST + "?latitude=1&longitude="), 400, "GET", FORECAST);
        assertRejected(call("GET", CITIES + "?query=cordoba&offset=100"), 400, "GET", CITIES);
        assertRejected(call("GET", WEATHER + "?latitude=1&longitude=1&x=%ZZ"), 400, "GET", WEATHER);
        assertRejected(callWith("POST", NEAREST, JSON, "{\"latitude\":\"1\",\"longitude\":2}".getBytes(StandardCharsets.UTF_8)),
                400, "POST", NEAREST);
        assertRejected(callWith("POST", NEAREST, JSON, (LOCATION + " ".repeat(1100)).getBytes(StandardCharsets.UTF_8)),
                413, "POST", NEAREST);
        assertRejected(callWith("POST", NEAREST, "text/plain", LOCATION.getBytes(StandardCharsets.UTF_8)), 415,
                "POST", NEAREST);
        assertThat(call("PUT", WEATHER + "?latitude=1&longitude=1").status()).isEqualTo(405);
        assertThat(call("GET", "/nope").status()).isEqualTo(404);
        assertThat(call("GET", WEATHER + "?latitude=1&longitude=1", "Accept: text/html").status()).isEqualTo(406);
        assertNoProviderCalls();

        // Lo único que sigue siendo 503 es la petición válida.
        Response stillBusy = call("GET", WEATHER + "?latitude=8.5&longitude=8.5");
        assertThat(stillBusy.status()).isEqualTo(503);
        assertJson("{\"code\":\"SERVICE_BUSY\"}", stillBusy.body());
    }

    // =====================================================================================
    // Contenido enviado a rutas y operaciones que no lo aceptan (FR-081, SC-005)
    // =====================================================================================

    static Stream<Arguments> routesThatDoNotTakeContent() {
        return Stream.of(
                Arguments.of("GET", CITIES + "?query=cordoba", JSON, 200),
                Arguments.of("GET", WEATHER + "?" + COORDINATES, JSON, 200),
                Arguments.of("GET", WEATHER + "?latitude=1e1&longitude=0", JSON, 400),
                Arguments.of("GET", FORECAST + "?" + COORDINATES, FORM, 200),
                Arguments.of("OPTIONS", CITIES, JSON, 200),
                Arguments.of("POST", CITIES + "?query=cordoba", JSON, 405),
                Arguments.of("POST", WEATHER + "?" + COORDINATES, FORM, 405),
                Arguments.of("PUT", CITIES + "?query=cordoba", JSON, 405),
                Arguments.of("PUT", CITIES + "?query=cordoba", FORM, 405),
                Arguments.of("PATCH", WEATHER + "?" + COORDINATES, FORM, 405),
                Arguments.of("DELETE", FORECAST + "?" + COORDINATES, FORM, 405),
                Arguments.of("GET", NEAREST, JSON, 405),
                Arguments.of("PUT", NEAREST, JSON, 405),
                Arguments.of("PUT", NEAREST, FORM, 405),
                Arguments.of("DELETE", NEAREST, FORM, 405),
                Arguments.of("POST", "/nope", JSON, 404),
                Arguments.of("PUT", "/nope", FORM, 404),
                Arguments.of("PATCH", "/Zqxwvpath", FORM, 404),
                Arguments.of("DELETE", "/api/v1/cities/", FORM, 404));
    }

    @ParameterizedTest(name = "{0} {1} con {2} declarado y no enviado: {3} en menos de 1 s (005, FR-081, FR-021)")
    @MethodSource("routesThatDoNotTakeContent")
    void declaredContentIsNotAwaited(String method, String target, String contentType, int status) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head(method, target, "Content-Type: " + contentType,
                    "Content-Length: " + OFFERED));

            Response response = http.readResponse(Duration.ofSeconds(3));

            assertThat(response.elapsed()).as("tiempo hasta la respuesta, sin que llegue el contenido")
                    .isLessThan(Duration.ofSeconds(1));
            assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        }
        assertNoProviderCallsExceptValid(status);
    }

    @ParameterizedTest(name = "{0} {1} con 300 MB declarados ({2}): {3} antes de terminar y con pocos bytes aceptados (005, FR-081, SC-005)")
    @MethodSource("routesThatDoNotTakeContent")
    void aHugeDeclaredContentIsNotReadNorAccumulated(String method, String target, String contentType, int status) {
        try (RawHttp http = RawHttp.open(port)) {
            Streamed streamed = http.stream(
                    RawHttp.head(method, target, "Content-Type: " + contentType, "Content-Length: " + OFFERED),
                    false, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertThat(streamed.response().status()).as("respuesta: %s", streamed.response().body()).isEqualTo(status);
            assertThat(streamed.completed()).as("el servidor dejó de leer: no se envió todo").isFalse();
            assertThat(streamed.bytesWritten()).as("bytes que el servidor dejó entrar de 300 MB").isLessThan(BOUNDED);
        }
        assertNoProviderCallsExceptValid(status);
    }

    @ParameterizedTest(name = "{0} {1} con 300 MB por partes ({2}): {3} antes de terminar y con pocos bytes aceptados (005, FR-081, SC-005)")
    @MethodSource("routesThatDoNotTakeContent")
    void aHugeChunkedContentIsNotReadNorAccumulated(String method, String target, String contentType, int status) {
        try (RawHttp http = RawHttp.open(port)) {
            Streamed streamed = http.stream(
                    RawHttp.head(method, target, "Content-Type: " + contentType, "Transfer-Encoding: chunked"),
                    true, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertThat(streamed.response().status()).as("respuesta: %s", streamed.response().body()).isEqualTo(status);
            assertThat(streamed.completed()).as("el servidor dejó de leer: no se envió todo").isFalse();
            assertThat(streamed.bytesWritten()).as("bytes que el servidor dejó entrar de 300 MB").isLessThan(BOUNDED);
        }
        assertNoProviderCallsExceptValid(status);
    }

    @Test
    @DisplayName("El contenido de un GET no se interpreta: un formulario no aporta los parámetros que faltan (005, FR-081, FR-023)")
    void contentOfAGetIsNotInterpreted() {
        byte[] form = "latitude=-31.42&longitude=-64.18".getBytes(StandardCharsets.UTF_8);

        assertRejected(callWith("GET", WEATHER, FORM, form), 400, "GET", WEATHER);
        assertRejected(callWith("GET", FORECAST + "?latitude=-31.42", FORM, form), 400, "GET", FORECAST);
        assertRejected(callWith("GET", CITIES, FORM, "query=cordoba".getBytes(StandardCharsets.UTF_8)), 400, "GET",
                CITIES);
    }

    // =====================================================================================
    // Cabeceras que identifican el producto (FR-037, FR-038)
    // =====================================================================================

    /** Cabeceras cuyo fin es identificar el producto, la versión o el servidor (FR-037). */
    private static final Set<String> PRODUCT_HEADERS = Set.of("server", "x-powered-by", "x-aspnet-version",
            "x-aspnetmvc-version", "x-generator", "x-application-context", "x-runtime", "x-version", "x-served-by",
            "x-backend-server", "via");

    /** Nombres de productos y plataformas que ninguna cabecera, sea cual sea su nombre, puede publicar. */
    private static final Pattern PRODUCT_NAMES = Pattern.compile(
            "tomcat|spring|jetty|undertow|netty|apache|coyote|\\bjava\\b|\\bjdk\\b|next\\.?js|\\bnode\\b|\\bexpress\\b",
            Pattern.CASE_INSENSITIVE);

    /** Una respuesta de cada clase que produce el backend: correctas, rechazos, errores y métodos sin uso. */
    static Stream<Arguments> everyKindOfResponse() {
        String oversized = " ".repeat(2000);
        return Stream.of(
                Arguments.of("GET", CITIES + "?query=cordoba", 200, null),
                Arguments.of("GET", WEATHER + "?" + COORDINATES, 200, null),
                Arguments.of("GET", FORECAST + "?" + COORDINATES, 200, null),
                Arguments.of("POST", NEAREST, 200, LOCATION),
                Arguments.of("HEAD", CITIES + "?query=cordoba", 200, null),
                Arguments.of("OPTIONS", CITIES, 200, null),
                Arguments.of("GET", CITIES + "?query=ab", 400, null),
                Arguments.of("GET", CITIES + "?query=cordoba&x=%ZZ", 400, null),
                Arguments.of("POST", NEAREST, 400, "{}"),
                Arguments.of("GET", "/nope", 404, null),
                Arguments.of("GET", "/api/v1/unknown", 404, null),
                Arguments.of("GET", "/actuator/env", 404, null),
                Arguments.of("POST", "/nope", 404, null),
                Arguments.of("POST", CITIES + "?query=cordoba", 405, null),
                Arguments.of("DELETE", WEATHER + "?" + COORDINATES, 405, null),
                Arguments.of("GET", NEAREST, 405, null),
                Arguments.of("GET", CITIES + "?query=cordoba", 406, "Accept: text/html"),
                Arguments.of("POST", NEAREST, 413, oversized),
                Arguments.of("POST", NEAREST, 415, "<location/>"));
    }

    @ParameterizedTest(name = "{0} {1} ({2}): la respuesta no lleva cabeceras de producto (005, FR-037, FR-038)")
    @MethodSource("everyKindOfResponse")
    void noResponseCarriesProductHeaders(String method, String target, int status, String content) {
        Response response = switch (status) {
            case 406 -> call(method, target, content);
            case 415 -> callWith(method, target, "application/xml", content.getBytes(StandardCharsets.UTF_8));
            case 413, 400, 200 -> method.equals("POST")
                    ? callWith(method, target, JSON, content.getBytes(StandardCharsets.UTF_8))
                    : call(method, target);
            default -> method.equals("POST")
                    ? callWith(method, target, JSON, "{}".getBytes(StandardCharsets.UTF_8))
                    : call(method, target);
        };

        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        assertThat(response.headers().keySet()).as("(005, FR-037) cabeceras de la respuesta %s %s", method, target)
                .doesNotContainAnyElementsOf(PRODUCT_HEADERS);
        response.headers().forEach((name, value) -> assertThat(value)
                .as("(005, FR-037) valor de la cabecera %s en %s %s", name, method, target)
                .doesNotContainPattern(PRODUCT_NAMES));
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** Sin llamadas a proveedores, salvo las que hace una petición válida (200). */
    private void assertNoProviderCallsExceptValid(int status) {
        if (status != 200) {
            assertNoProviderCalls();
        }
    }

    private void assertNoProviderCalls() {
        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-026) GeoNames no recibe llamadas").isZero();
        assertThat(providers.arrivals(OPEN_METEO)).as("(005, FR-026) Open-Meteo no recibe llamadas").isZero();
    }

    /**
     * El rechazo del contrato: el estado, el cuerpo {@code INVALID_REQUEST} (ninguno si el método no lo
     * admite en la respuesta), el tipo JSON y, en los estados que el contrato declara, la conformidad con él.
     */
    private void assertRejected(Response response, int status, String method, String path) {
        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        if (method.equals("HEAD")) {
            assertThat(response.body()).isEmpty();
        } else {
            assertJson(INVALID_REQUEST, response.body());
            assertThat(response.header("content-type")).as("tipo de la respuesta").startsWith(JSON);
            if (status == 400 || status == 413 || status == 415) {
                assertConforms(response, path, method.equals("POST") ? Request.Method.POST : Request.Method.GET);
            }
        }
        assertNoProviderCalls();
    }

    /** {@code INVALID_REQUEST} o ningún cuerpo (FR-028): ninguno si el método no lo admite, y en TRACE lo decide la plataforma. */
    private static void assertBodyIsContractOrNone(Response response, String method) {
        if (method.equals("HEAD") || method.equals("TRACE") || response.body().isEmpty()) {
            assertThat(response.body()).as("HEAD y TRACE: sin cuerpo o el del contrato")
                    .satisfiesAnyOf(body -> assertThat(body).isEmpty(), body -> assertJson(INVALID_REQUEST, body));
            return;
        }
        assertJson(INVALID_REQUEST, response.body());
        assertThat(response.header("content-type")).as("tipo de la respuesta").startsWith(JSON);
    }

    private static Set<String> allowedOf(Response response) {
        String allow = response.header("allow");
        assertThat(allow).as("cabecera Allow").isNotNull();
        return Arrays.stream(allow.split(",")).map(String::trim).map(token -> token.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    private static void assertJson(String expected, String actual) {
        try {
            JSONAssert.assertEquals(expected, actual, true);
        } catch (Exception | AssertionError e) {
            throw new AssertionError("Cuerpo esperado " + expected + " pero fue '" + actual + "'", e);
        }
    }

    /** La respuesta cumple {@code contract/openapi.yaml} (estado declarado y cuerpo según su esquema). */
    private static void assertConforms(Response response, String path, Request.Method method) {
        SimpleResponse.Builder expected = SimpleResponse.Builder.status(response.status()).withBody(response.body());
        if (response.header("content-type") != null) {
            expected.withContentType(response.header("content-type"));
        }
        ValidationReport report = VALIDATOR.validateResponse(path, method, expected.build());
        assertThat(report.hasErrors()).as("conforme al contrato: %s", report.getMessages()).isFalse();
    }

    /** Petición sin contenido. */
    private Response call(String method, String target, String... headers) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head(method, target, headers));
            return http.readResponse(Duration.ofSeconds(10), method.equals("HEAD"));
        }
    }

    /** Petición con el tamaño declarado y el contenido entero. */
    private Response callWith(String method, String target, String contentType, byte[] body, String... headers) {
        try (RawHttp http = RawHttp.open(port)) {
            String[] all = Arrays.copyOf(headers, headers.length + 2);
            all[headers.length] = "Content-Type: " + contentType;
            all[headers.length + 1] = "Content-Length: " + body.length;
            http.send(RawHttp.head(method, target, all)).send(body);
            return http.readResponse(Duration.ofSeconds(10), method.equals("HEAD"));
        }
    }
}
