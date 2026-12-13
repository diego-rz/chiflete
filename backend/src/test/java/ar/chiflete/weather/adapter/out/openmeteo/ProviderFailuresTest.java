package ar.chiflete.weather.adapter.out.openmeteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;

/**
 * Los fallos de Open-Meteo se traducen a excepciones de puerto sin detalles del proveedor ni de
 * la petición (FR-022a, FR-023, Principio V). Cubre los tres adaptadores.
 */
class ProviderFailuresTest {

    private static final String REASON = "Latitude must be in range of -90 to 90°. Given: 999.0.";

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of("5xx", withServerError(), ProviderUnavailableException.class),
                Arguments.of("400 con reason", withBadRequest()
                        .body(Fixtures.read("error-400.json")).contentType(MediaType.APPLICATION_JSON),
                        ProviderUnavailableException.class),
                Arguments.of("conexión rechazada", withException(new ConnectException("refused")),
                        ProviderUnavailableException.class),
                Arguments.of("JSON inválido", withSuccess("{not json", MediaType.APPLICATION_JSON),
                        ProviderUnavailableException.class),
                Arguments.of("lectura agotada (socket)", withException(new SocketTimeoutException("Read timed out")),
                        ProviderTimeoutException.class),
                Arguments.of("lectura agotada (cliente JDK)", withException(new HttpTimeoutException("request timed out")),
                        ProviderTimeoutException.class),
                Arguments.of("conexión agotada (cliente JDK)",
                        withException(new HttpConnectTimeoutException("connect timed out")),
                        ProviderTimeoutException.class));
    }

    @ParameterizedTest(name = "búsqueda: {0}")
    @MethodSource("failures")
    void cityCatalogTranslatesFailures(String name, ResponseCreator response, Class<? extends Throwable> expected) {
        assertTranslated(response, expected, client -> new OpenMeteoCityCatalog(client, client).search("cordoba", 6));
    }

    @ParameterizedTest(name = "clima: {0}")
    @MethodSource("failures")
    void weatherProviderTranslatesFailures(String name, ResponseCreator response, Class<? extends Throwable> expected) {
        assertTranslated(response, expected, client -> new OpenMeteoWeatherProvider(client).current(999, 0));
    }

    @ParameterizedTest(name = "pronóstico: {0}")
    @MethodSource("failures")
    void dailyForecastProviderTranslatesFailures(String name, ResponseCreator response,
            Class<? extends Throwable> expected) {
        assertTranslated(response, expected, client -> new OpenMeteoDailyForecastProvider(client).daily(999, 0));
    }

    private static void assertTranslated(ResponseCreator response, Class<? extends Throwable> expected,
            Consumer<RestClient> call) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://provider.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(anything()).andRespond(response);

        Throwable thrown = catchThrowable(() -> call.accept(builder.build()));

        assertThat(thrown).isExactlyInstanceOf(expected);
        assertThat(thrown.getMessage()).isNull();
        assertThat(thrown.getCause()).isNull();
        assertThat(thrown.toString()).doesNotContain(REASON).doesNotContain("cordoba");
    }

    // ---- Cupo agotado de Open-Meteo (005, FR-005, research R2) ----

    private static final String QUOTA_REASON_TEXT = "API request limit exceeded";

    private static ResponseCreator tooManyRequests(String body, String rateLimitWindow) {
        var response = withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON).body(body);
        if (rateLimitWindow != null) {
            response.header("X-RateLimit-Window", rateLimitWindow);
        }
        return response;
    }

    /** Qué aviso llega y si es el del minuto (pausa de 60 s) o cualquier otro (15 min). */
    static Stream<Arguments> quotaNotices() {
        return Stream.of(
                Arguments.of("minuto, con cabecera", Fixtures.read("error-429-minutely.json"), "60", true),
                Arguments.of("minuto, sin cabecera: por el motivo", Fixtures.read("error-429-minutely.json"), null, true),
                Arguments.of("hora, con cabecera", Fixtures.read("error-429-hourly.json"), "3600", false),
                Arguments.of("hora, sin cabecera: por el motivo", Fixtures.read("error-429-hourly.json"), null, false),
                Arguments.of("día, con cabecera", Fixtures.read("error-429-daily.json"), "86400", false),
                Arguments.of("día, sin cabecera: por el motivo", Fixtures.read("error-429-daily.json"), null, false),
                Arguments.of("la cabecera manda sobre el motivo", Fixtures.read("error-429-minutely.json"), "3600", false),
                Arguments.of("otro 429", "{\"error\":true,\"reason\":\"Request rejected.\"}", null, false),
                Arguments.of("429 con cuerpo ilegible", "{not json", null, false),
                Arguments.of("429 sin cuerpo", "", null, false));
    }

    @ParameterizedTest(name = "búsqueda, {0}")
    @MethodSource("quotaNotices")
    void cityCatalogReportsAnExhaustedQuota(String name, String body, String window, boolean perMinute) {
        assertQuotaNotice(tooManyRequests(body, window), perMinute,
                client -> new OpenMeteoCityCatalog(client, client).search("cordoba", 6));
    }

    @ParameterizedTest(name = "consulta por id, {0}")
    @MethodSource("quotaNotices")
    void cityLookupReportsAnExhaustedQuota(String name, String body, String window, boolean perMinute) {
        assertQuotaNotice(tooManyRequests(body, window), perMinute,
                client -> new OpenMeteoCityCatalog(client, client).findById(3860259));
    }

    @ParameterizedTest(name = "clima, {0}")
    @MethodSource("quotaNotices")
    void weatherProviderReportsAnExhaustedQuota(String name, String body, String window, boolean perMinute) {
        assertQuotaNotice(tooManyRequests(body, window), perMinute,
                client -> new OpenMeteoWeatherProvider(client).current(-31.4, -64.2));
    }

    @ParameterizedTest(name = "pronóstico, {0}")
    @MethodSource("quotaNotices")
    void dailyForecastProviderReportsAnExhaustedQuota(String name, String body, String window, boolean perMinute) {
        assertQuotaNotice(tooManyRequests(body, window), perMinute,
                client -> new OpenMeteoDailyForecastProvider(client).daily(-31.4, -64.2));
    }

    static Stream<Consumer<RestClient>> allCalls() {
        return Stream.of(
                client -> new OpenMeteoCityCatalog(client, client).search("cordoba", 6),
                client -> new OpenMeteoCityCatalog(client, client).findById(3860259),
                client -> new OpenMeteoWeatherProvider(client).current(-31.4, -64.2),
                client -> new OpenMeteoDailyForecastProvider(client).daily(-31.4, -64.2));
    }

    @ParameterizedTest
    @MethodSource("allCalls")
    void tooManyConcurrentRequestsIsAProviderFailureNotAnExhaustedQuota(Consumer<RestClient> call) {
        // Sin cabecera de ventana: no es cupo agotado, es un fallo del proveedor (502) sin pausa.
        assertTranslated(tooManyRequests(Fixtures.read("error-429-concurrent.json"), null),
                ProviderUnavailableException.class, call);
    }

    @ParameterizedTest
    @MethodSource("allCalls")
    void anotherClientErrorIsStillAProviderFailure(Consumer<RestClient> call) {
        assertTranslated(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":true,\"reason\":\"Forbidden.\"}"),
                ProviderUnavailableException.class, call);
    }

    private static void assertQuotaNotice(ResponseCreator response, boolean perMinute, Consumer<RestClient> call) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://provider.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(anything()).andRespond(response);

        Throwable thrown = catchThrowable(() -> call.accept(builder.build()));

        assertThat(thrown).isExactlyInstanceOf(ProviderQuotaExhaustedException.class);
        assertThat(((ProviderQuotaExhaustedException) thrown).perMinute()).isEqualTo(perMinute);
        // Ni el texto del proveedor ni la petición salen de la excepción (FR-053).
        assertThat(thrown.getMessage()).isNull();
        assertThat(thrown.getCause()).isNull();
        assertThat(thrown.toString()).doesNotContain(QUOTA_REASON_TEXT).doesNotContain("cordoba");
    }
}
