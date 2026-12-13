package ar.chiflete.weather.adapter.in.web;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
 * Contenido acotado de la operación de ubicación (005, US2), contra el servidor HTTP real y con
 * sockets: es lo único que ve un cliente que declara un tamaño y no lo envía, o que envía sin
 * declarar. Cada petición abre su conexión y la cierra; el contenido grande se genera en flujo, sin
 * reservarlo en memoria.
 *
 * <p>Los proveedores son simulados y cuentan sus llamadas: ninguna petición rechazada puede
 * producir una (FR-026). Los topes se fijan bajos para comprobar también que un rechazo no consume
 * y que se decide antes que la saturación (FR-080).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "chiflete.limits.open-meteo.per-minute=5",
        "chiflete.limits.geonames.per-hour=12"})
@Import(MutableClockConfiguration.class)
class BoundedContentContractTest {

    private static final String PATH = "/api/v1/nearest-city";
    private static final String CONTRACT = "../contract/openapi.yaml";
    private static final String JSON = "application/json";
    private static final String LOCATION = "{\"latitude\":-31.42,\"longitude\":-64.18}";
    private static final String INVALID_REQUEST = "{\"code\":\"INVALID_REQUEST\"}";
    private static final int LIMIT = 1024;
    private static final long MEGABYTE = 1024L * 1024;
    /** Lo que se ofrece en las pruebas de flujo (SC-005). */
    private static final long OFFERED = 300 * MEGABYTE;
    /**
     * Lo que puede haber entregado el cliente cuando el servidor corta: lo que absorben los búferes de
     * los dos extremos y lo que el servidor descarta tras responder. Una quinta parte de lo ofrecido:
     * un servidor que leyera todo o no se detuviera lo superaría en segundos.
     */
    private static final long BOUNDED = 64 * MEGABYTE;
    private static final Duration RESPONSE_WAIT = Duration.ofSeconds(10);
    private static final Duration CUT_GRACE = Duration.ofSeconds(5);

    private static final OpenApiInteractionValidator VALIDATOR = OpenApiInteractionValidator.createFor(CONTRACT)
            .build();

    private static SimulatedProviders providers;
    private static boolean warm;

    @LocalServerPort
    int port;

    @Autowired
    MutableClock clock;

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
    void isolateFromOtherTests() {
        // Más de 24 h: ningún consumo ni pausa de las pruebas anteriores sigue vigente.
        clock.advance(Duration.ofHours(25));
        providers.useClock(clock);
        if (!warm) {
            // La primera petición paga el arranque de las clases: no se mide.
            assertThat(whole(JSON, LOCATION.getBytes(StandardCharsets.UTF_8)).status()).isEqualTo(200);
            clock.advance(Duration.ofHours(25));
            warm = true;
        }
        providers.reset();
    }

    // =====================================================================================
    // En el límite: 1024 bytes se aceptan (FR-020)
    // =====================================================================================

    @ParameterizedTest(name = "1024 bytes, {0}: se acepta por tamaño y responde como siempre (005, FR-020)")
    @ValueSource(strings = {"con espacios al final y tamaño declarado", "con espacios al principio y tamaño declarado",
            "por partes, sin tamaño declarado"})
    void exactlyTheLimitIsAcceptedBySize(String variant) {
        byte[] body = variant.contains("principio") ? padBefore(LIMIT) : padAfter(LIMIT);

        Response response = variant.startsWith("por partes") ? chunked(JSON, body) : whole(JSON, body);

        assertThat(body).hasSize(LIMIT);
        assertAccepted(response);
    }

    @Test
    @DisplayName("Una ubicación válida y pequeña responde 200 conforme al contrato, con la ciudad y la distancia (005, FR-020, FR-029)")
    void aSmallValidLocationIsAnsweredAsBefore() {
        Response response = whole(JSON, LOCATION.getBytes(StandardCharsets.UTF_8));

        assertAccepted(response);
        assertThat(response.body()).contains("\"city\"").contains("\"distance\"");
        assertThat(providers.arrivals(GEONAMES)).as("GeoNames recibe su llamada").isEqualTo(1);
    }

    // =====================================================================================
    // Por encima del límite: 413 sin esperar el contenido (FR-020, FR-021)
    // =====================================================================================

    @Test
    @DisplayName("1025 bytes enviados completos con tamaño declarado: 413 y ninguna llamada a un proveedor (005, FR-020, FR-026)")
    void oneByteOverTheLimitIsRejected() {
        Response response = whole(JSON, padAfter(LIMIT + 1));

        assertRejected(response, 413);
    }

    @Test
    @DisplayName("1025 bytes por partes, sin tamaño declarado: 413 y ninguna llamada a un proveedor (005, FR-020, FR-021, FR-026)")
    void oneByteOverTheLimitInChunksIsRejected() {
        Response response = chunked(JSON, padAfter(LIMIT + 1));

        assertRejected(response, 413);
    }

    @ParameterizedTest(name = "se declaran {0} bytes y se envían {1}: 413 en menos de 1 s, sin esperar el resto (005, FR-020, FR-021)")
    @CsvSource({"1025,0", "1025,100", "2048,1000", "314572800,0"})
    void declaredOverTheLimitIsRejectedWithoutWaitingForTheContent(long declared, int sent) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", PATH, "Content-Type: " + JSON, "Content-Length: " + declared));
            http.send(" ".repeat(sent));

            Response response = http.readResponse(Duration.ofSeconds(2));

            assertThat(response.elapsed()).as("tiempo hasta la respuesta, sin que llegue el contenido")
                    .isLessThan(Duration.ofSeconds(1));
            assertRejected(response, 413);
        }
    }

    @Test
    @DisplayName("Se ofrecen 300 MB por partes, sin tamaño: 413 antes de terminar y con los bytes aceptados acotados (005, FR-021, SC-005)")
    void aHugeChunkedContentIsCutShort() {
        try (RawHttp http = RawHttp.open(port)) {
            Streamed streamed = http.stream(
                    RawHttp.head("POST", PATH, "Content-Type: " + JSON, "Transfer-Encoding: chunked"),
                    true, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertRejected(streamed.response(), 413);
            assertThat(streamed.completed()).as("el servidor dejó de leer: no se envió todo").isFalse();
            assertThat(streamed.bytesWritten()).as("bytes que el servidor dejó entrar de 300 MB")
                    .isLessThan(BOUNDED);
        }
    }

    @Test
    @DisplayName("Se declaran 300 MB y se envían: 413 antes de terminar y con los bytes aceptados acotados (005, FR-020, FR-021, SC-005)")
    void aHugeDeclaredContentIsCutShort() {
        try (RawHttp http = RawHttp.open(port)) {
            Streamed streamed = http.stream(
                    RawHttp.head("POST", PATH, "Content-Type: " + JSON, "Content-Length: " + OFFERED),
                    false, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).as("la respuesta llega sin esperar los 300 MB").isNotNull();
            assertRejected(streamed.response(), 413);
            assertThat(streamed.completed()).isFalse();
            assertThat(streamed.bytesWritten()).isLessThan(BOUNDED);
        }
    }

    // =====================================================================================
    // Tipo de contenido (FR-022)
    // =====================================================================================

    @ParameterizedTest(name = "contenido pequeño declarado como {0}: 415 y ninguna llamada a un proveedor (005, FR-022, FR-026, FR-028)")
    @NullSource
    @ValueSource(strings = {"text/plain", "application/x-www-form-urlencoded", "application/xml",
            "multipart/form-data; boundary=x", "application/jsonp", "application/json5", "text/json"})
    void anotherTypeOrNoneIsRejected(String contentType) {
        Response response = whole(contentType, LOCATION.getBytes(StandardCharsets.UTF_8));

        assertRejected(response, 415);
    }

    @ParameterizedTest(name = "juego de caracteres declarado ({0}): se acepta (005, FR-022)")
    @ValueSource(strings = {"application/json; charset=utf-8", "application/json;charset=UTF-8",
            "application/json; charset=ISO-8859-1"})
    void jsonWithACharsetIsAccepted(String contentType) {
        Response response = whole(contentType, LOCATION.getBytes(StandardCharsets.UTF_8));

        assertAccepted(response);
    }

    @Test
    @DisplayName("Tipo no admitido y 1025 bytes declarados sin enviar: prevalece 415 y responde en menos de 1 s (005, FR-022, FR-080)")
    void wrongTypeBeatsOversizeWithoutWaiting() {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", PATH, "Content-Type: text/plain", "Content-Length: " + (LIMIT + 1)));

            Response response = http.readResponse(Duration.ofSeconds(2));

            assertThat(response.elapsed()).isLessThan(Duration.ofSeconds(1));
            assertRejected(response, 415);
        }
    }

    @Test
    @DisplayName("Tipo no admitido y 300 MB por partes: prevalece 415 y los bytes aceptados quedan acotados (005, FR-022, FR-080, SC-005)")
    void wrongTypeWithAHugeContentIsCutShort() {
        try (RawHttp http = RawHttp.open(port)) {
            Streamed streamed = http.stream(
                    RawHttp.head("POST", PATH, "Content-Type: text/plain", "Transfer-Encoding: chunked"),
                    true, OFFERED, RESPONSE_WAIT, CUT_GRACE);

            assertThat(streamed.response()).isNotNull();
            assertRejected(streamed.response(), 415);
            assertThat(streamed.completed()).isFalse();
            assertThat(streamed.bytesWritten()).isLessThan(BOUNDED);
        }
    }

    @Test
    @DisplayName("Contenido enorme que ni siquiera es JSON: prevalece 413 sobre 400 (005, FR-020, FR-080)")
    void oversizeBeatsAnUnreadableBody() {
        byte[] garbage = "no es json ".repeat(200).getBytes(StandardCharsets.UTF_8);

        Response response = whole(JSON, garbage);

        assertThat(garbage.length).isGreaterThan(LIMIT);
        assertRejected(response, 413);
    }

    // =====================================================================================
    // Un rechazo no consume y se decide antes que la saturación (FR-026, FR-080)
    // =====================================================================================

    @Test
    @DisplayName("Los rechazos por tamaño o tipo no consumen cupo y prevalecen sobre el 503 por saturación (005, FR-026, FR-080)")
    void rejectionsConsumeNothingAndComeBeforeBusy() {
        // Cinco veces más rechazos que ubicaciones caben en el tope de GeoNames (12 créditos = 4).
        for (int i = 0; i < 20; i++) {
            assertRejected(whole(JSON, padAfter(LIMIT + 1)), 413);
            assertRejected(whole("text/plain", LOCATION.getBytes(StandardCharsets.UTF_8)), 415);
        }
        assertThat(providers.arrivals(GEONAMES) + providers.arrivals(OPEN_METEO)).isZero();

        // El tope sigue entero: caben las 4 ubicaciones válidas, y la siguiente es saturación.
        for (int i = 0; i < 4; i++) {
            assertAccepted(whole(JSON, LOCATION.getBytes(StandardCharsets.UTF_8)));
        }
        Response busy = whole(JSON, LOCATION.getBytes(StandardCharsets.UTF_8));
        assertThat(busy.status()).isEqualTo(503);
        assertJson("{\"code\":\"SERVICE_BUSY\"}", busy.body());

        // Con el servicio saturado, los rechazos siguen siendo los suyos.
        providers.reset();
        assertRejected(whole(JSON, padAfter(LIMIT + 1)), 413);
        assertRejected(whole("text/plain", LOCATION.getBytes(StandardCharsets.UTF_8)), 415);
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** 200 y cuerpo conforme al contrato. */
    private void assertAccepted(Response response) {
        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(200);
        assertConforms(response);
    }

    /** El rechazo del contrato (estado y {@code INVALID_REQUEST}), sin llamadas a ningún proveedor. */
    private void assertRejected(Response response, int status) {
        assertThat(response.status()).as("respuesta: %s", response.body()).isEqualTo(status);
        assertJson(INVALID_REQUEST, response.body());
        assertConforms(response);
        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-026) GeoNames no recibe llamadas").isZero();
        assertThat(providers.arrivals(OPEN_METEO)).as("(005, FR-026) Open-Meteo no recibe llamadas").isZero();
    }

    private static void assertJson(String expected, String actual) {
        try {
            JSONAssert.assertEquals(expected, actual, true);
        } catch (Exception | AssertionError e) {
            throw new AssertionError("Cuerpo esperado " + expected + " pero fue '" + actual + "'", e);
        }
    }

    /** La respuesta cumple {@code contract/openapi.yaml}: estado declarado y cuerpo según su esquema (FR-028, FR-029). */
    private static void assertConforms(Response response) {
        SimpleResponse.Builder expected = SimpleResponse.Builder.status(response.status()).withBody(response.body());
        if (response.header("content-type") != null) {
            expected.withContentType(response.header("content-type"));
        }
        ValidationReport report = VALIDATOR.validateResponse(PATH, Request.Method.POST, expected.build());
        assertThat(report.hasErrors()).as("conforme al contrato: %s", report.getMessages()).isFalse();
    }

    /** Petición con tamaño declarado y el contenido entero. */
    private Response whole(String contentType, byte[] body) {
        try (RawHttp http = RawHttp.open(port)) {
            String[] headers = contentType == null
                    ? new String[] {"Content-Length: " + body.length}
                    : new String[] {"Content-Type: " + contentType, "Content-Length: " + body.length};
            http.send(RawHttp.head("POST", PATH, headers)).send(body);
            return http.readResponse(Duration.ofSeconds(10));
        }
    }

    /** Petición por partes (sin tamaño declarado), en tres trozos. */
    private Response chunked(String contentType, byte[] body) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head("POST", PATH, "Content-Type: " + contentType, "Transfer-Encoding: chunked"));
            int cut = body.length / 3;
            int[][] pieces = {{0, cut}, {cut, 2 * cut}, {2 * cut, body.length}};
            for (int[] piece : pieces) {
                int length = piece[1] - piece[0];
                http.send(Integer.toHexString(length) + "\r\n");
                http.send(Arrays.copyOfRange(body, piece[0], piece[1]));
                http.send("\r\n");
            }
            http.send("0\r\n\r\n");
            return http.readResponse(Duration.ofSeconds(10));
        }
    }

    /** Un JSON válido seguido de espacios hasta ocupar exactamente {@code size} bytes. */
    private static byte[] padAfter(int size) {
        return (LOCATION + " ".repeat(Math.max(0, size - LOCATION.length()))).getBytes(StandardCharsets.UTF_8);
    }

    /** Lo mismo con los espacios antes del JSON. */
    private static byte[] padBefore(int size) {
        return (" ".repeat(Math.max(0, size - LOCATION.length())) + LOCATION).getBytes(StandardCharsets.UTF_8);
    }
}
