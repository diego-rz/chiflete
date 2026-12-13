package ar.chiflete.weather.usage;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static ar.chiflete.weather.usage.UsageTestSupport.assertBusy;
import static ar.chiflete.weather.usage.UsageTestSupport.assertStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.ProviderBodies;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.support.SimulatedProviders.Behavior;
import ar.chiflete.weather.usage.UsageTestSupport.Op;
import ar.chiflete.weather.usage.UsageTestSupport.Reply;

/**
 * Las respuestas guardadas del clima actual y del pronóstico, con la aplicación completa (005, US8): el
 * proveedor es un {@code HttpServer} local que cuenta las llamadas de cada dato y el tiempo es un
 * {@link MutableClock}; nada espera de verdad (salvo los tiempos agotados, que duran lo que el plazo de
 * lectura) y nada depende de márgenes de tiempo. Solo se observa lo que ve un cliente y el proveedor.
 *
 * <p>Las respuestas guardadas viven en beans que comparten las pruebas de esta clase, así que cada
 * prueba empieza avanzando el reloj más de 24 horas (lo guardado antes caduca) y usa ciudades propias.
 * El proveedor genera la hora de la observación y las fechas del pronóstico a partir del reloj de
 * pruebas ({@link ProviderBodies}), porque las capturas tienen fechas del pasado.
 *
 * <p>Los topes de Open-Meteo son altos (3 500 por minuto, el resto sin efecto) porque la carga de 10 000
 * ciudades hace 10 000 llamadas por dato; las pruebas que necesitan el tope lo alcanzan con búsquedas, que
 * nunca se guardan.
 */
@SpringBootTest(properties = {
        "chiflete.limits.open-meteo.per-minute=3500",
        "chiflete.limits.open-meteo.per-hour=1000000",
        "chiflete.limits.open-meteo.per-day=10000000",
        // Un tiempo agotado dura lo que este plazo, no los 3 s de producción.
        "spring.http.clients.read-timeout=2s"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
class SavedResponsesAcceptanceTest {

    private static final int PER_MINUTE = 3500;
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);
    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");
    /** Más que el plazo de lectura: el cliente se rinde antes de que el proveedor conteste. */
    private static final long HOLD_MILLIS = 2600;
    private static final int CAPACITY = 1000;
    private static final int CITIES = 10_000;

    /** Cada dato guardado, con su operación. */
    enum Kind {
        WEATHER("/api/v1/current-weather"),
        FORECAST("/api/v1/daily-forecast");

        final String path;

        Kind(String path) {
            this.path = path;
        }
    }

    private static final AtomicInteger FRESH = new AtomicInteger();
    private static boolean warm;
    private static SimulatedProviders providers;

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    Upstream upstream;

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
        // A un segundo entero: las horas de observación del proveedor son de segundos enteros.
        clock.set(Instant.ofEpochSecond(clock.instant().getEpochSecond() + 1));
        providers.useClock(clock);
        providers.reset();
        upstream = new Upstream(clock);
        providers.respondWith(OPEN_METEO, "/v1/forecast", upstream.behavior());
        if (!warm) {
            // La primera petición paga el arranque de las clases: no se mide.
            assertThat(send(Op.SEARCH).status()).isEqualTo(200);
            clock.advance(Duration.ofHours(25));
            clock.set(Instant.ofEpochSecond(clock.instant().getEpochSecond() + 1));
            providers.reset();
            providers.respondWith(OPEN_METEO, "/v1/forecast", upstream.behavior());
            warm = true;
        }
    }

    // =====================================================================================
    // Lo que el proveedor recibe y entrega
    // =====================================================================================

    /** Qué hace el proveedor con el clima y con el pronóstico, y cuántas llamadas recibió de cada uno. */
    static final class Upstream {

        enum Mode {
            OK, ERROR, TIMEOUT, EMPTY, WITHOUT_ZONE, UNREADABLE_ZONE
        }

        final AtomicInteger weatherCalls = new AtomicInteger();
        final AtomicInteger forecastCalls = new AtomicInteger();
        volatile Mode weatherMode = Mode.OK;
        volatile Mode forecastMode = Mode.OK;
        volatile Duration observationAge = Duration.ofMinutes(10);
        volatile ZoneId zone = CORDOBA;
        private final MutableClock clock;

        Upstream(MutableClock clock) {
            this.clock = clock;
        }

        int calls(Kind kind) {
            return (kind == Kind.WEATHER ? weatherCalls : forecastCalls).get();
        }

        void mode(Kind kind, Mode mode) {
            if (kind == Kind.WEATHER) {
                weatherMode = mode;
            } else {
                forecastMode = mode;
            }
        }

        Behavior behavior() {
            return (exchange, okBody) -> {
                String query = exchange.getRequestURI().getRawQuery();
                boolean daily = query != null && query.contains("daily=");
                (daily ? forecastCalls : weatherCalls).incrementAndGet();
                Mode mode = daily ? forecastMode : weatherMode;
                Instant now = clock.instant();
                switch (mode) {
                    case ERROR -> SimulatedProviders.reply(500, "{\"error\":true}", null).respond(exchange, okBody);
                    case TIMEOUT -> {
                        Thread.sleep(HOLD_MILLIS);
                        // El cliente ya se rindió: el error de escritura se ignora.
                        try {
                            SimulatedProviders.reply(200, daily ? ProviderBodies.forecast(zone, now)
                                    : ProviderBodies.weather(now, observationAge), null).respond(exchange, okBody);
                        } catch (IOException clientGone) {
                            // Es lo que se quería provocar.
                        }
                    }
                    case EMPTY -> SimulatedProviders.reply(200, ProviderBodies.emptyForecast(), null)
                            .respond(exchange, okBody);
                    case WITHOUT_ZONE -> SimulatedProviders.reply(200, ProviderBodies.forecastWithoutZone(zone, now),
                            null).respond(exchange, okBody);
                    case UNREADABLE_ZONE -> SimulatedProviders.reply(200,
                            ProviderBodies.forecastWithUnreadableZone(zone, now), null).respond(exchange, okBody);
                    case OK -> SimulatedProviders.reply(200, daily ? ProviderBodies.forecast(zone, now)
                            : ProviderBodies.weather(now, observationAge), null).respond(exchange, okBody);
                }
            };
        }
    }

    // =====================================================================================
    // Peticiones
    // =====================================================================================

    private Reply send(Op op) {
        return new UsageTestSupport(mvc).send(op);
    }

    private Reply query(Kind kind, String latitude, String longitude) {
        try {
            MvcResult result = mvc.perform(get(URI.create(kind.path + "?latitude=" + latitude + "&longitude="
                    + longitude))).andReturn();
            return new Reply(result.getResponse().getStatus(),
                    result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("La petición no llegó a responderse", e);
        }
    }

    private Reply getOk(Kind kind, String latitude, String longitude) {
        Reply reply = query(kind, latitude, longitude);
        assertThat(reply.status()).as("%s %s,%s: %s", kind, latitude, longitude, reply.body()).isEqualTo(200);
        return reply;
    }

    /** Coordenadas que ninguna otra prueba usa: la latitud sube con cada ciudad nueva. */
    private static String[] freshCity() {
        int n = FRESH.getAndIncrement();
        return new String[] {String.format(Locale.ROOT, "%.2f", 60 + n * 0.01), "10.50"};
    }

    /** La ciudad {@code i} de la carga de 10 000: una cuadrícula de latitudes de -50 a -0,5 y longitudes de -170 a -21,5. */
    private static String[] gridCity(int i) {
        return new String[] {String.format(Locale.ROOT, "%.1f", -50.0 + (i / 100) * 0.5),
                String.format(Locale.ROOT, "%.1f", -170.0 + (i % 100) * 1.5)};
    }

    private static String observedAt(Reply reply) {
        return JsonPath.read(reply.body(), "$.observedAt");
    }

    private static String firstDay(Reply reply) {
        return JsonPath.read(reply.body(), "$.days[0].date");
    }

    private int providerCalls() {
        return providers.arrivals(OPEN_METEO);
    }

    // =====================================================================================
    // Reutilización durante 5 minutos (FR-013, FR-061, SC-011, SC-012)
    // =====================================================================================

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("100 consultas sucesivas de una ciudad en menos de 5 minutos hacen una sola llamada al proveedor y reciben lo mismo (005, FR-013, FR-068, SC-011)")
    void hundredQueriesInUnderFiveMinutesCallTheProviderOnce(Kind kind) {
        String[] city = freshCity();
        Reply first = getOk(kind, city[0], city[1]);
        Instant obtained = clock.instant();

        for (int i = 1; i < 100; i++) {
            clock.advance(Duration.ofMillis(2900));
            Reply reply = getOk(kind, city[0], city[1]);
            assertThat(reply.body()).as("(005, FR-013) la consulta %d recibe los mismos datos", i + 1)
                    .isEqualTo(first.body());
        }

        assertThat(Duration.between(obtained, clock.instant())).as("las 100 consultas caben en menos de 5 minutos")
                .isLessThan(FIVE_MINUTES);
        assertThat(upstream.calls(kind)).as("(005, SC-011) llamadas al proveedor del dato %s", kind).isEqualTo(1);
        assertThat(providerCalls()).as("(005, SC-011) llamadas al proveedor, de cualquier tipo").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("A los 4 min 59,999 s se sirve lo guardado; a los 5 min exactos se vuelve a pedir, y servir no prolonga el plazo (005, FR-061, SC-012)")
    void aSavedResponseExpiresFiveMinutesAfterTheProviderAnswered(Kind kind) {
        String[] city = freshCity();
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).isEqualTo(1);

        clock.advance(Duration.ofMinutes(2));
        getOk(kind, city[0], city[1]);
        clock.advance(Duration.ofMinutes(2).plusSeconds(59).plusMillis(999));
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-061) a los 4 min 59,999 s se sirve lo guardado").isEqualTo(1);

        clock.advance(Duration.ofMillis(1));
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-061) a los 5 min exactos se vuelve a pedir, aunque se sirvió antes")
                .isEqualTo(2);

        // El plazo de la nueva respuesta cuenta desde que se obtuvo, no desde la primera.
        clock.advance(Duration.ofMinutes(4).plusSeconds(59).plusMillis(999));
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).isEqualTo(2);
        clock.advance(Duration.ofMillis(1));
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-061) la respuesta nueva también caduca a los 5 min").isEqualTo(3);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("Una respuesta vencida no se sirve nunca, ni siquiera si el proveedor falla (005, FR-061, SC-012)")
    void anExpiredResponseIsNeverServedEvenIfTheProviderFails(Kind kind) {
        String[] city = freshCity();
        getOk(kind, city[0], city[1]);
        upstream.mode(kind, Upstream.Mode.ERROR);

        // Vigente: aunque el proveedor falle, se sirve lo guardado (FR-065).
        clock.advance(Duration.ofMinutes(1));
        getOk(kind, city[0], city[1]);

        clock.advance(Duration.ofMinutes(4));
        Reply reply = query(kind, city[0], city[1]);

        assertStatus(reply, 502, "PROVIDER_UNAVAILABLE");
        assertThat(upstream.calls(kind)).isEqualTo(2);
    }

    // =====================================================================================
    // La clave: tipo de dato y coordenadas por su valor numérico exacto (FR-060)
    // =====================================================================================

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("1, 1.0, 1.00 y %2B1 son la misma ciudad: una sola llamada (005, FR-060)")
    void differentWritingsOfTheSameNumberShareTheSavedResponse(Kind kind) {
        List<String[]> writings = List.of(
                new String[] {"11", "22"},
                new String[] {"11.0", "22.0"},
                new String[] {"11.00", "22.00"},
                new String[] {"%2B11", "%2B22"},
                new String[] {"%2B11.0", "22"},
                new String[] {"11", "%2B22.00"});

        Reply first = getOk(kind, writings.get(0)[0], writings.get(0)[1]);
        for (String[] writing : writings) {
            Reply reply = getOk(kind, writing[0], writing[1]);
            assertThat(reply.body()).as("(005, FR-060) %s,%s", writing[0], writing[1]).isEqualTo(first.body());
        }

        assertThat(upstream.calls(kind)).as("(005, FR-060) llamadas al proveedor").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("-0 y 0 son la misma coordenada, en la latitud y en la longitud (005, FR-060)")
    void negativeZeroAndZeroAreTheSameCoordinate(Kind kind) {
        for (String zero : List.of("0", "-0", "0.0", "-0.0", "%2B0", "-0.00")) {
            getOk(kind, zero, "33");
        }
        assertThat(upstream.calls(kind)).as("(005, FR-060) -0 y 0 en la latitud").isEqualTo(1);

        for (String zero : List.of("0", "-0", "0.0", "-0.0", "%2B0", "-0.00")) {
            getOk(kind, "44", zero);
        }
        assertThat(upstream.calls(kind)).as("(005, FR-060) -0 y 0 en la longitud, otra ciudad").isEqualTo(2);

        getOk(kind, "-0", "-0");
        getOk(kind, "0", "0");
        assertThat(upstream.calls(kind)).as("(005, FR-060) (0, 0) y (-0, -0) son una ciudad más").isEqualTo(3);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("Una diferencia mínima en el valor, el signo o el orden de las coordenadas es otra ciudad (005, FR-060)")
    void aMinimalDifferenceIsAnotherCity(Kind kind) {
        String latitude = "12";
        String longitude = "23";
        String nextLatitude = Double.toString(Math.nextUp(12.0));
        String nextLongitude = Double.toString(Math.nextUp(23.0));
        List<String[]> different = List.of(
                new String[] {latitude, longitude},
                new String[] {nextLatitude, longitude},
                new String[] {latitude, nextLongitude},
                new String[] {"-12", longitude},
                new String[] {latitude, "-23"},
                new String[] {longitude, latitude},
                new String[] {"12.000001", longitude});

        for (String[] city : different) {
            getOk(kind, city[0], city[1]);
        }
        assertThat(upstream.calls(kind)).as("(005, FR-060) cada una es una ciudad distinta").isEqualTo(different.size());

        for (String[] city : different) {
            getOk(kind, city[0], city[1]);
        }
        assertThat(upstream.calls(kind)).as("(005, FR-060) repetirlas no llama otra vez").isEqualTo(different.size());
    }

    @Test
    @DisplayName("El tipo de dato es parte de la clave: el clima guardado no sirve al pronóstico, ni al revés (005, FR-060)")
    void theKindOfDataIsPartOfTheKey() {
        String[] city = freshCity();

        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(upstream.calls(Kind.WEATHER)).isEqualTo(1);
        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-060) el pronóstico no se sirvió del clima").isEqualTo(1);

        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(upstream.calls(Kind.WEATHER)).isEqualTo(1);
        assertThat(upstream.calls(Kind.FORECAST)).isEqualTo(1);
    }

    // =====================================================================================
    // Lo que no se guarda (FR-062, FR-063)
    // =====================================================================================

    @Test
    @DisplayName("La búsqueda y la identificación por ubicación llaman siempre al proveedor, aunque se repitan (005, FR-062)")
    void searchAndLocationAlwaysCallTheProviders() {
        for (int i = 0; i < 3; i++) {
            assertThat(send(Op.SEARCH).status()).isEqualTo(200);
        }
        assertThat(providers.calls(OPEN_METEO)).as("(005, FR-062) tres búsquedas, tres llamadas")
                .filteredOn(call -> call.path().equals("/v1/search")).hasSize(3);

        for (int i = 0; i < 3; i++) {
            assertThat(send(Op.LOCATION).status()).isEqualTo(200);
        }
        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-062) tres ubicaciones, tres llamadas a GeoNames")
                .isEqualTo(3);
        assertThat(providers.calls(OPEN_METEO)).filteredOn(call -> call.path().equals(SimulatedProviders.OPEN_METEO_GET))
                .as("(005, FR-062) y tres a Open-Meteo para completar la ciudad").hasSize(3);
    }

    enum Failure {
        PROVIDER_ERROR(Upstream.Mode.ERROR, 502, "PROVIDER_UNAVAILABLE"),
        TIMEOUT(Upstream.Mode.TIMEOUT, 504, "PROVIDER_TIMEOUT");

        final Upstream.Mode mode;
        final int status;
        final String code;

        Failure(Upstream.Mode mode, int status, String code) {
            this.mode = mode;
            this.status = status;
            this.code = code;
        }
    }

    @ParameterizedTest(name = "{0} · {1}")
    @MethodSource("failuresOfEachKind")
    @DisplayName("Tras un fallo o un tiempo agotado se vuelve a llamar al proveedor, y solo la respuesta correcta se guarda (005, FR-063)")
    void afterAFailureOrATimeoutTheProviderIsCalledAgain(Kind kind, Failure failure) {
        String[] city = freshCity();
        upstream.mode(kind, failure.mode);

        assertStatus(query(kind, city[0], city[1]), failure.status, failure.code);
        assertThat(upstream.calls(kind)).isEqualTo(1);

        upstream.mode(kind, Upstream.Mode.OK);
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-063) se vuelve a llamar tras %s", failure).isEqualTo(2);

        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-063) la respuesta correcta sí se guarda").isEqualTo(2);
    }

    static Stream<Arguments> failuresOfEachKind() {
        return Stream.of(Kind.values())
                .flatMap(kind -> Stream.of(Failure.values()).map(failure -> Arguments.of(kind, failure)));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("Tras un rechazo por cupo agotado del proveedor se vuelve a llamar cuando termina la pausa (005, FR-063)")
    void afterARejectionTheProviderIsCalledAgain(Kind kind) {
        String[] city = freshCity();
        providers.respondWith(OPEN_METEO, "/v1/forecast",
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));

        assertBusy(query(kind, city[0], city[1]));
        // Durante la pausa, ni se llama ni queda nada guardado.
        assertBusy(query(kind, city[0], city[1]));
        assertThat(providerCalls()).isEqualTo(1);

        providers.respondWith(OPEN_METEO, "/v1/forecast", upstream.behavior());
        clock.advance(Duration.ofSeconds(61));
        getOk(kind, city[0], city[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-063) terminada la pausa se vuelve a llamar").isEqualTo(1);
        assertThat(providerCalls()).isEqualTo(2);

        getOk(kind, city[0], city[1]);
        assertThat(providerCalls()).as("(005, FR-063) la respuesta correcta sí se guarda").isEqualTo(2);
    }

    @Test
    @DisplayName("Un pronóstico sin días es un fallo y no se guarda (005, FR-063)")
    void aForecastWithoutDaysIsNotSaved() {
        String[] city = freshCity();
        upstream.mode(Kind.FORECAST, Upstream.Mode.EMPTY);

        assertStatus(query(Kind.FORECAST, city[0], city[1]), 502, "PROVIDER_UNAVAILABLE");
        assertStatus(query(Kind.FORECAST, city[0], city[1]), 502, "PROVIDER_UNAVAILABLE");
        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-063) cada consulta llama al proveedor").isEqualTo(2);

        upstream.mode(Kind.FORECAST, Upstream.Mode.OK);
        getOk(Kind.FORECAST, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(upstream.calls(Kind.FORECAST)).isEqualTo(3);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Upstream.Mode.class, names = {"WITHOUT_ZONE", "UNREADABLE_ZONE"})
    @DisplayName("Un pronóstico sin zona legible se entrega, pero no se guarda: no se puede saber cuándo cambia el día (005, FR-066, FR-063)")
    void aForecastWithoutAReadableZoneIsDeliveredButNotSaved(Upstream.Mode mode) {
        String[] city = freshCity();
        upstream.mode(Kind.FORECAST, mode);

        for (int i = 0; i < 3; i++) {
            Reply reply = getOk(Kind.FORECAST, city[0], city[1]);
            assertThat(JsonPath.<Integer>read(reply.body(), "$.days.length()")).isEqualTo(7);
        }

        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-066) cada consulta llama al proveedor").isEqualTo(3);
    }

    // =====================================================================================
    // Como máximo 1 000 de cada tipo; se descarta la obtenida hace más tiempo (FR-064, SC-013)
    // =====================================================================================

    @ParameterizedTest(name = "{0}")
    @EnumSource(Kind.class)
    @DisplayName("Tras consultar 10 000 ciudades quedan 1 000 guardadas y se descarta la obtenida hace más tiempo (005, FR-064, SC-013)")
    void tenThousandCitiesLeaveOnlyTheThousandMostRecent(Kind kind) {
        for (int i = 0; i < CITIES; i++) {
            String[] city = gridCity(i);
            Reply reply = query(kind, city[0], city[1]);
            assertThat(reply.status()).as("ciudad %d: %s", i, reply.body()).isEqualTo(200);
            if ((i + 1) % 1000 == 0) {
                // 1 000 llamadas cada 25 s: bajo el tope por minuto, y toda la carga cabe en menos de 5 minutos.
                clock.advance(Duration.ofSeconds(25));
            }
        }
        assertThat(upstream.calls(kind)).as("cada ciudad nueva llamó una vez").isEqualTo(CITIES);

        // Las 1 000 más recientes se sirven. Se consultan de la más nueva a la más antigua: si el descarte
        // fuera por último uso, y no por antigüedad de la obtención, cambiaría cuál se descarta después.
        for (int i = CITIES - 1; i >= CITIES - CAPACITY; i--) {
            String[] city = gridCity(i);
            getOk(kind, city[0], city[1]);
        }
        assertThat(upstream.calls(kind)).as("(005, SC-013) las 1 000 últimas estaban guardadas").isEqualTo(CITIES);

        // Una ciudad nueva descarta la obtenida hace más tiempo (la 9 000), no la menos usada (la 9 999).
        String[] fresh = gridCity(0);
        String[] newest = gridCity(CITIES - 1);
        String[] oldestKept = gridCity(CITIES - CAPACITY);
        String[] justOutside = gridCity(CITIES - CAPACITY - 1);

        getOk(kind, justOutside[0], justOutside[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-064) la 8 999 ya no estaba guardada").isEqualTo(CITIES + 1);
        getOk(kind, newest[0], newest[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-064) la más reciente sigue guardada").isEqualTo(CITIES + 1);
        getOk(kind, oldestKept[0], oldestKept[1]);
        assertThat(upstream.calls(kind)).as("(005, FR-064) se descartó la obtenida hace más tiempo, la 9 000")
                .isEqualTo(CITIES + 2);
        getOk(kind, fresh[0], fresh[1]);
        assertThat(upstream.calls(kind)).as("(005, SC-013) la primera ciudad ya no estaba guardada")
                .isEqualTo(CITIES + 3);
    }

    // =====================================================================================
    // Con el proveedor saturado, en pausa o caído se sirve lo guardado (FR-065)
    // =====================================================================================

    @Test
    @DisplayName("En pausa por cupo agotado se sirve lo guardado, que no consume, hasta que vence; entonces se muestra la saturación (005, FR-065, FR-061)")
    void savedResponsesAreServedWhileTheProviderIsPaused() {
        String[] city = freshCity();
        String[] other = freshCity();
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(providerCalls()).isEqualTo(2);

        // El cupo por hora agotado pausa al proveedor 15 minutos.
        providers.respondWith(OPEN_METEO, "/v1/search",
                SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"));
        assertBusy(send(Op.SEARCH));
        int arrivals = providerCalls();

        clock.advance(Duration.ofMinutes(2));
        for (int i = 0; i < 20; i++) {
            getOk(Kind.WEATHER, city[0], city[1]);
            getOk(Kind.FORECAST, city[0], city[1]);
        }
        assertThat(providerCalls()).as("(005, FR-065) lo guardado no llama al proveedor en pausa").isEqualTo(arrivals);
        assertBusy(query(Kind.WEATHER, other[0], other[1]));
        assertBusy(query(Kind.FORECAST, other[0], other[1]));
        assertThat(providerCalls()).as("lo que no está guardado sigue en pausa").isEqualTo(arrivals);

        clock.advance(Duration.ofMinutes(2).plusSeconds(59).plusMillis(999));
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        clock.advance(Duration.ofMillis(1));
        assertBusy(query(Kind.WEATHER, city[0], city[1]));
        assertBusy(query(Kind.FORECAST, city[0], city[1]));
        assertThat(providerCalls()).as("(005, FR-065) al vencer, la pausa decide").isEqualTo(arrivals);
    }

    @Test
    @DisplayName("Con el tope alcanzado se sirve lo guardado, y servirlo no consume del tope (005, FR-065)")
    void savedResponsesAreServedAtTheLimitAndDoNotConsumeIt() {
        String[] city = freshCity();
        String[] other = freshCity();
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);

        // Las búsquedas nunca se guardan: llenan el tope por minuto salvo las dos llamadas que caben.
        while (providerCalls() < PER_MINUTE - 2) {
            assertThat(send(Op.SEARCH).status()).isEqualTo(200);
        }
        assertThat(providerCalls()).isEqualTo(PER_MINUTE - 2);

        // Cien consultas de cada dato guardado: si consumieran, las dos búsquedas siguientes ya no cabrían.
        for (int i = 0; i < 100; i++) {
            getOk(Kind.WEATHER, city[0], city[1]);
            getOk(Kind.FORECAST, city[0], city[1]);
        }
        assertThat(providerCalls()).as("(005, FR-065) servir lo guardado no llama al proveedor")
                .isEqualTo(PER_MINUTE - 2);
        assertThat(send(Op.SEARCH).status()).as("(005, FR-065) lo guardado no consumió: cabe la penúltima").isEqualTo(200);
        assertThat(send(Op.SEARCH).status()).as("(005, FR-065) lo guardado no consumió: cabe la última").isEqualTo(200);

        // Ahora sí: el tope está alcanzado.
        assertBusy(send(Op.SEARCH));
        assertBusy(query(Kind.WEATHER, other[0], other[1]));
        assertBusy(query(Kind.FORECAST, other[0], other[1]));
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(providerCalls()).isEqualTo(PER_MINUTE);
    }

    @Test
    @DisplayName("Con el proveedor caído se sirve lo guardado hasta que vence; entonces falla como antes (005, FR-065, FR-061)")
    void savedResponsesAreServedWhileTheProviderIsDown() {
        String[] city = freshCity();
        String[] other = freshCity();
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        upstream.mode(Kind.WEATHER, Upstream.Mode.ERROR);
        upstream.mode(Kind.FORECAST, Upstream.Mode.ERROR);

        clock.advance(Duration.ofMinutes(2));
        getOk(Kind.WEATHER, city[0], city[1]);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(upstream.calls(Kind.WEATHER)).isEqualTo(1);
        assertThat(upstream.calls(Kind.FORECAST)).isEqualTo(1);
        assertStatus(query(Kind.WEATHER, other[0], other[1]), 502, "PROVIDER_UNAVAILABLE");
        assertStatus(query(Kind.FORECAST, other[0], other[1]), 502, "PROVIDER_UNAVAILABLE");

        clock.advance(Duration.ofMinutes(3));
        assertStatus(query(Kind.WEATHER, city[0], city[1]), 502, "PROVIDER_UNAVAILABLE");
        assertStatus(query(Kind.FORECAST, city[0], city[1]), 502, "PROVIDER_UNAVAILABLE");
    }

    @Test
    @DisplayName("Con el servicio saturado y solo el clima guardado, el clima responde 200 y el pronóstico 503 (005, FR-065, escenario 8)")
    void savedWeatherWithoutASavedForecastWhileBusy() {
        String[] city = freshCity();
        getOk(Kind.WEATHER, city[0], city[1]);
        Reply saved = getOk(Kind.WEATHER, city[0], city[1]);
        providers.respondWith(OPEN_METEO, "/v1/search",
                SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"));
        assertBusy(send(Op.SEARCH));
        int arrivals = providerCalls();

        Reply weather = getOk(Kind.WEATHER, city[0], city[1]);
        Reply forecast = query(Kind.FORECAST, city[0], city[1]);

        assertThat(weather.body()).as("(005, FR-065) el clima guardado se muestra completo").isEqualTo(saved.body());
        assertBusy(forecast);
        assertThat(providerCalls()).as("el pronóstico no guardado no llamó al proveedor en pausa").isEqualTo(arrivals);
    }

    // =====================================================================================
    // El día de la ciudad (FR-066)
    // =====================================================================================

    @ParameterizedTest(name = "zona {0}")
    @ValueSource(strings = {"America/Argentina/Cordoba", "Pacific/Honolulu", "Asia/Tokyo", "Pacific/Auckland"})
    @DisplayName("Un pronóstico guardado no se sirve cuando empieza otro día en la ciudad, aunque no hayan pasado 5 minutos (005, FR-066, SC-012)")
    void aSavedForecastIsNotServedOnceTheDayChangesInTheCity(String zoneId) {
        ZoneId zone = ZoneId.of(zoneId);
        upstream.zone = zone;
        String[] city = freshCity();
        Instant midnight = clock.instant().atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
        Instant start = midnight.minusSeconds(120);
        if (!start.isAfter(clock.instant())) {
            start = start.plus(Duration.ofDays(1));
            midnight = midnight.plus(Duration.ofDays(1));
        }
        clock.set(start);
        LocalDate today = start.atZone(zone).toLocalDate();

        Reply first = getOk(Kind.FORECAST, city[0], city[1]);
        Reply weather = getOk(Kind.WEATHER, city[0], city[1]);
        assertThat(firstDay(first)).as("(005, FR-066) el primer día es la fecha local de la ciudad")
                .isEqualTo(today.toString());

        // Un segundo antes de la medianoche local: sigue siendo el mismo día.
        clock.advance(Duration.ofSeconds(119));
        assertThat(getOk(Kind.FORECAST, city[0], city[1]).body()).isEqualTo(first.body());
        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-066) antes de la medianoche local se sirve lo guardado")
                .isEqualTo(1);

        // Un segundo después, con menos de 5 minutos desde que se obtuvo: es otro día.
        clock.advance(Duration.ofSeconds(2));
        Reply next = getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(Duration.between(start, clock.instant())).isLessThan(FIVE_MINUTES);
        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-066) tras la medianoche local se vuelve a pedir")
                .isEqualTo(2);
        assertThat(firstDay(next)).as("(005, FR-066) Hoy es el nuevo día").isEqualTo(today.plusDays(1).toString());

        // El clima no depende del día: sigue vigente sus 5 minutos.
        assertThat(getOk(Kind.WEATHER, city[0], city[1]).body()).isEqualTo(weather.body());
        assertThat(upstream.calls(Kind.WEATHER)).as("(005, FR-066) el clima guardado sigue sirviéndose").isEqualTo(1);
        getOk(Kind.FORECAST, city[0], city[1]);
        assertThat(upstream.calls(Kind.FORECAST)).as("el pronóstico nuevo también se guarda").isEqualTo(2);
    }

    @ParameterizedTest(name = "zona {0}")
    @ValueSource(strings = {"America/Argentina/Cordoba", "Pacific/Auckland"})
    @DisplayName("El cambio de día en UTC no vuelve a pedir un pronóstico si el día de la ciudad es el mismo (005, FR-066)")
    void theUtcDayChangeAloneDoesNotInvalidateAForecast(String zoneId) {
        ZoneId zone = ZoneId.of(zoneId);
        upstream.zone = zone;
        String[] city = freshCity();
        Instant utcMidnight = clock.instant().atZone(ZoneId.of("UTC")).toLocalDate().plusDays(1)
                .atStartOfDay(ZoneId.of("UTC")).toInstant();
        if (!utcMidnight.minusSeconds(120).isAfter(clock.instant())) {
            utcMidnight = utcMidnight.plus(Duration.ofDays(1));
        }
        clock.set(utcMidnight.minusSeconds(120));
        Reply first = getOk(Kind.FORECAST, city[0], city[1]);

        clock.advance(Duration.ofMinutes(4));

        assertThat(clock.instant()).as("ya pasó la medianoche UTC").isAfter(utcMidnight);
        assertThat(getOk(Kind.FORECAST, city[0], city[1]).body()).isEqualTo(first.body());
        assertThat(upstream.calls(Kind.FORECAST)).as("(005, FR-066) es el mismo día en la ciudad").isEqualTo(1);
    }

    // =====================================================================================
    // Desactualizado mientras está guardada, con su hora original (FR-067, FR-068)
    // =====================================================================================

    @Test
    @DisplayName("Una observación que pasa de 2 horas mientras está guardada sale marcada, con la hora de la observación (005, FR-067, FR-068)")
    void anObservationThatTurnsTwoHoursOldWhileSavedIsMarkedStale() {
        String[] city = freshCity();
        upstream.observationAge = Duration.ofMinutes(119);
        Instant fetched = clock.instant();
        Instant observed = fetched.minus(Duration.ofMinutes(119));

        Reply first = getOk(Kind.WEATHER, city[0], city[1]);
        assertThat(JsonPath.<Boolean>read(first.body(), "$.stale")).as("a las 1 h 59 min no está desactualizada")
                .isFalse();
        assertThat(OffsetDateTime.parse(observedAt(first)).toInstant()).isEqualTo(observed);

        // Exactamente 2 horas: todavía no es "más de 2 horas".
        clock.advance(Duration.ofMinutes(1));
        Reply atTwoHours = getOk(Kind.WEATHER, city[0], city[1]);
        assertThat(JsonPath.<Boolean>read(atTwoHours.body(), "$.stale")).as("(005, FR-067) con 2 h exactas no se marca")
                .isFalse();

        // Un segundo más: se marca, y la hora sigue siendo la de la observación, no la de la entrega.
        clock.advance(Duration.ofSeconds(1));
        Reply later = getOk(Kind.WEATHER, city[0], city[1]);
        assertThat(JsonPath.<Boolean>read(later.body(), "$.stale")).as("(005, FR-067) con más de 2 h se marca")
                .isTrue();
        assertThat(observedAt(later)).as("(005, FR-068) la misma hora de observación").isEqualTo(observedAt(first));

        clock.advance(Duration.ofMinutes(2));
        Reply last = getOk(Kind.WEATHER, city[0], city[1]);
        assertThat(JsonPath.<Boolean>read(last.body(), "$.stale")).isTrue();
        assertThat(observedAt(last)).isEqualTo(observedAt(first));
        assertThat(upstream.calls(Kind.WEATHER)).as("(005, FR-067) todas se sirvieron de lo guardado").isEqualTo(1);
    }

    @Test
    @DisplayName("La hora de observación es la del proveedor, no la de la entrega ni la del guardado (005, FR-068)")
    void theObservationTimeIsTheProvidersNotTheDeliverys() {
        String[] city = freshCity();
        upstream.observationAge = Duration.ofMinutes(10);
        Instant observed = clock.instant().minus(Duration.ofMinutes(10));

        Reply first = getOk(Kind.WEATHER, city[0], city[1]);
        clock.advance(Duration.ofMinutes(4));
        Reply later = getOk(Kind.WEATHER, city[0], city[1]);

        assertThat(OffsetDateTime.parse(observedAt(first)).toInstant()).isEqualTo(observed);
        assertThat(observedAt(later)).as("(005, FR-068) la entrega 4 minutos después no cambia la hora")
                .isEqualTo(observedAt(first));
        assertThat(upstream.calls(Kind.WEATHER)).isEqualTo(1);
    }
}
