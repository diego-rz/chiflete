package ar.chiflete.weather.adapter.in.web;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.RawHttp;
import ar.chiflete.weather.support.RawHttp.Response;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.support.SimulatedProviders.Behavior;

/**
 * Toda respuesta de la API lleva {@code Cache-Control: no-store}: las correctas, las de error, los
 * rechazos de la guarda y los métodos sin uso (005, US8, FR-071). El plazo de 5 minutos de las respuestas
 * guardadas (FR-061) tiene que ser el único, así que ni el navegador ni un intermediario las guardan;
 * lo declara {@code contract/openapi.yaml}.
 *
 * <p>Va contra el servidor HTTP real y con sockets, porque lo que cuenta es lo que recibe un cliente,
 * también de las respuestas que entrega el contenedor y no los controladores. Los proveedores son un
 * {@code HttpServer} local y los fallos, los tiempos agotados y la saturación se provocan en él. La
 * salud y las métricas, que se sirven por otro puerto y no son la API, no entran.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Un tiempo agotado dura lo que este plazo, no los 3 s de producción.
        "spring.http.clients.read-timeout=1s"})
@Import(MutableClockConfiguration.class)
class NoStoreContractTest {

    private static final String JSON = "application/json";
    private static final String LOCATION = "{\"latitude\":-31.42,\"longitude\":-64.18}";
    private static final String CITIES = "/api/v1/cities";
    private static final String WEATHER = "/api/v1/current-weather";
    private static final String FORECAST = "/api/v1/daily-forecast";
    private static final String NEAREST = "/api/v1/nearest-city";
    /** Más que el plazo de lectura del cliente de Open-Meteo (1 s) y que el de GeoNames (2 s). */
    private static final long SLOW_OPEN_METEO = 1500;
    private static final long SLOW_GEONAMES = 2600;

    private static final AtomicInteger FRESH = new AtomicInteger();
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
        // Más de 24 h: ni lo guardado, ni el consumo, ni las pausas de las pruebas anteriores siguen vigentes.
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

    // =====================================================================================
    // Una respuesta de cada clase (FR-071)
    // =====================================================================================

    /** Qué provoca un caso en los proveedores simulados. */
    @FunctionalInterface
    interface Setup {

        void apply(SimulatedProviders providers);
    }

    /** Qué petición hace un caso. */
    @FunctionalInterface
    interface Send {

        Response run(NoStoreContractTest test);
    }

    record Probe(String name, int status, Setup setup, Send send) {

        @Override
        public String toString() {
            return name + " → " + status;
        }
    }

    private static final Setup NOTHING = providers -> {
    };

    private static Setup openMeteo(String path, Behavior behavior) {
        return providers -> providers.respondWith(OPEN_METEO, path, behavior);
    }

    private static Setup geoNames(Behavior behavior) {
        return providers -> providers.respondWith(GEONAMES, behavior);
    }

    private static Behavior serverError() {
        return SimulatedProviders.reply(500, "{\"error\":true}", null);
    }

    private static Behavior slow(long millis) {
        return (exchange, okBody) -> {
            Thread.sleep(millis);
            try {
                SimulatedProviders.ok().respond(exchange, okBody);
            } catch (java.io.IOException clientGone) {
                // El cliente ya se rindió: es lo que se quería provocar.
            }
        };
    }

    private static Behavior openMeteoQuotaExhausted() {
        return SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600");
    }

    private static Send get(String path) {
        return test -> test.call("GET", path);
    }

    /** Clima o pronóstico de una ciudad que ninguna otra petición pidió: nunca sale de lo guardado. */
    private static Send fresh(String path) {
        return test -> test.call("GET", path + "?" + freshCoordinates());
    }

    private static String freshCoordinates() {
        return String.format(Locale.ROOT, "latitude=%.2f&longitude=10.75", 63 + FRESH.getAndIncrement() * 0.01);
    }

    private static Send locate(String body) {
        return test -> test.callWith("POST", NEAREST, JSON, body.getBytes(StandardCharsets.UTF_8));
    }

    static Stream<Probe> everyKindOfResponse() {
        String oversized = " ".repeat(2000);
        return Stream.of(
                // Correctas
                new Probe("búsqueda", 200, NOTHING, get(CITIES + "?query=cordoba")),
                new Probe("clima", 200, NOTHING, fresh(WEATHER)),
                new Probe("pronóstico", 200, NOTHING, fresh(FORECAST)),
                new Probe("ubicación", 200, NOTHING, locate(LOCATION)),
                new Probe("búsqueda (HEAD)", 200, NOTHING, test -> test.call("HEAD", CITIES + "?query=cordoba")),
                new Probe("búsqueda (OPTIONS)", 200, NOTHING, test -> test.call("OPTIONS", CITIES)),
                // Parámetros y contenido incorrectos
                new Probe("búsqueda con texto corto", 400, NOTHING, get(CITIES + "?query=ab")),
                new Probe("búsqueda mal codificada", 400, NOTHING, get(CITIES + "?query=%ZZ")),
                new Probe("clima con latitud fuera de rango", 400, NOTHING, get(WEATHER + "?latitude=91&longitude=0")),
                new Probe("pronóstico sin longitud", 400, NOTHING, get(FORECAST + "?latitude=1")),
                new Probe("ubicación sin coordenadas", 400, NOTHING, locate("{}")),
                new Probe("ubicación con contenido de más de 1024 bytes", 413, NOTHING, locate(LOCATION + oversized)),
                new Probe("ubicación con otro tipo de contenido", 415, NOTHING,
                        test -> test.callWith("POST", NEAREST, "text/plain", LOCATION.getBytes(StandardCharsets.UTF_8))),
                new Probe("formato que no se ofrece", 406, NOTHING,
                        test -> test.call("GET", CITIES + "?query=cordoba", "Accept: text/html")),
                // Rutas y métodos que no se publican
                new Probe("ruta que no existe", 404, NOTHING, get("/api/v1/no-existe")),
                new Probe("la raíz", 404, NOTHING, get("/")),
                new Probe("método que la ruta no admite (DELETE)", 405, NOTHING, test -> test.call("DELETE", CITIES + "?query=cordoba")),
                new Probe("GET a la ubicación", 405, NOTHING, get(NEAREST)),
                // Sin ciudad
                new Probe("ubicación sin ciudad cerca", 404,
                        geoNames(SimulatedProviders.fixture(200, "/geonames/nearby-empty.json", null)), locate(LOCATION)),
                // Proveedor caído
                new Probe("búsqueda con el proveedor caído", 502, openMeteo("/v1/search", serverError()), get(CITIES + "?query=cordoba")),
                new Probe("clima con el proveedor caído", 502, openMeteo("/v1/forecast", serverError()), fresh(WEATHER)),
                new Probe("pronóstico con el proveedor caído", 502, openMeteo("/v1/forecast", serverError()), fresh(FORECAST)),
                new Probe("ubicación con GeoNames caído", 502, geoNames(serverError()), locate(LOCATION)),
                // Servicio saturado
                new Probe("búsqueda saturada", 503, openMeteo("/v1/search", openMeteoQuotaExhausted()),
                        get(CITIES + "?query=cordoba")),
                new Probe("clima saturado", 503, openMeteo("/v1/forecast", openMeteoQuotaExhausted()), fresh(WEATHER)),
                new Probe("pronóstico saturado", 503, openMeteo("/v1/forecast", openMeteoQuotaExhausted()), fresh(FORECAST)),
                new Probe("ubicación saturada", 503,
                        geoNames(SimulatedProviders.fixture(200, "/geonames/error-hourly-limit.json", null)), locate(LOCATION)),
                // Tiempo agotado
                new Probe("búsqueda con tiempo agotado", 504, openMeteo("/v1/search", slow(SLOW_OPEN_METEO)),
                        get(CITIES + "?query=cordoba")),
                new Probe("clima con tiempo agotado", 504, openMeteo("/v1/forecast", slow(SLOW_OPEN_METEO)), fresh(WEATHER)),
                new Probe("pronóstico con tiempo agotado", 504, openMeteo("/v1/forecast", slow(SLOW_OPEN_METEO)),
                        fresh(FORECAST)),
                new Probe("ubicación con tiempo agotado", 504, geoNames(slow(SLOW_GEONAMES)), locate(LOCATION)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyKindOfResponse")
    @DisplayName("Toda respuesta de la API, correcta o de error, lleva Cache-Control: no-store (005, FR-071)")
    void everyResponseOfTheApiCarriesNoStore(Probe probe) {
        probe.setup().apply(providers);

        Response response = probe.send().run(this);

        assertThat(response.status()).as("(005, FR-071) estado de la respuesta que se mide: %s", response.body())
                .isEqualTo(probe.status());
        assertThat(response.headerAll("cache-control")).as("(005, FR-071) Cache-Control de %s, una sola vez", probe.name())
                .containsExactly("no-store");
    }

    @Test
    @DisplayName("Una respuesta servida de lo guardado también lleva Cache-Control: no-store (005, FR-071, FR-061)")
    void aSavedResponseAlsoCarriesNoStore() {
        for (String path : new String[] {WEATHER, FORECAST}) {
            String query = path + "?" + freshCoordinates();
            Response first = call("GET", query);
            Response second = call("GET", query);

            assertThat(first.status()).isEqualTo(200);
            assertThat(second.status()).isEqualTo(200);
            assertThat(first.headerAll("cache-control")).as("(005, FR-071) la primera, del proveedor, una sola vez")
                    .containsExactly("no-store");
            assertThat(second.headerAll("cache-control")).as("(005, FR-071) la segunda, de lo guardado, una sola vez")
                    .containsExactly("no-store");
        }
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** Petición sin contenido. */
    Response call(String method, String target, String... headers) {
        try (RawHttp http = RawHttp.open(port)) {
            http.send(RawHttp.head(method, target, headers));
            return http.readResponse(Duration.ofSeconds(10), method.equals("HEAD"));
        }
    }

    /** Petición con el tamaño declarado y el contenido entero. */
    Response callWith(String method, String target, String contentType, byte[] body, String... headers) {
        try (RawHttp http = RawHttp.open(port)) {
            String[] all = Arrays.copyOf(headers, headers.length + 2);
            all[headers.length] = "Content-Type: " + contentType;
            all[headers.length + 1] = "Content-Length: " + body.length;
            http.send(RawHttp.head(method, target, all)).send(body);
            return http.readResponse(Duration.ofSeconds(10), method.equals("HEAD"));
        }
    }
}
