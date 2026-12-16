package ar.chiflete.weather.usage;

import static ar.chiflete.weather.support.SimulatedProviders.OPEN_METEO_GET;
import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static ar.chiflete.weather.usage.UsageTestSupport.DIRECT;
import static ar.chiflete.weather.usage.UsageTestSupport.assertBusy;
import static ar.chiflete.weather.usage.UsageTestSupport.assertStatus;
import static ar.chiflete.weather.usage.UsageTestSupport.cycle;
import static ar.chiflete.weather.usage.UsageTestSupport.maxInAnyPeriod;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.support.SimulatedProviders.Behavior;
import ar.chiflete.weather.support.SimulatedProviders.Call;
import ar.chiflete.weather.usage.UsageTestSupport.Op;
import ar.chiflete.weather.usage.UsageTestSupport.Reply;

/**
 * Los topes, la pausa y la respuesta de saturación de los proveedores, con la aplicación completa
 * (005, US1). Los proveedores son un {@code HttpServer} local que cuenta las llamadas, y el tiempo
 * es un {@link MutableClock}: nada espera de verdad y nada depende de márgenes de tiempo.
 *
 * <p>Los topes se reducen por configuración a 12 llamadas por minuto, 40 por hora y 100 por día en
 * Open-Meteo, y a 12 y 24 créditos en GeoNames (4 y 8 identificaciones). Cada prueba empieza
 * avanzando el reloj más de 24 horas, como fijan las convenciones, para que lo que dejó la anterior
 * (consumo, pausas) haya caducado.
 */
@SpringBootTest(properties = {
        "chiflete.limits.open-meteo.per-minute=12",
        "chiflete.limits.open-meteo.per-hour=40",
        "chiflete.limits.open-meteo.per-day=100",
        "chiflete.limits.geonames.per-hour=12",
        "chiflete.limits.geonames.per-day=24",
        // Las llamadas retenidas por las pruebas simultáneas no deben vencer por el tiempo real.
        "spring.http.clients.read-timeout=30s"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
class ProviderLimitsAcceptanceTest {

    private static final int PER_MINUTE = 12;
    private static final int PER_HOUR = 40;
    private static final int PER_DAY = 100;
    /** 12 créditos por hora a 3 créditos cada una. */
    private static final int LOCATIONS_PER_HOUR = 4;
    /** 24 créditos por día. */
    private static final int LOCATIONS_PER_DAY = 8;

    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration HOUR = Duration.ofHours(1);

    private static SimulatedProviders providers;

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    UsageTestSupport api;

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
        providers.reset();
        api = new UsageTestSupport(mvc);
    }

    // =====================================================================================
    // Ningún período móvil supera el tope (FR-001, FR-002, SC-001)
    // =====================================================================================

    @ParameterizedTest(name = "simultáneas = {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("10 veces el tope de Open-Meteo, sumando búsqueda, clima, pronóstico y ubicación (005, FR-001, SC-001)")
    void tenTimesTheOpenMeteoLimitNeverExceedsIt(boolean simultaneous) {
        List<Op> demand = cycle(10 * PER_MINUTE, Op.SEARCH, Op.CURRENT, Op.FORECAST, Op.LOCATION);

        List<Reply> replies = simultaneous ? simultaneously(demand, PER_MINUTE) : sequentially(demand);

        assertOnlyServedOrBusy(replies);
        assertThat(served(replies)).as("(005, FR-001) peticiones atendidas").isEqualTo(PER_MINUTE);
        assertThat(providers.arrivals(OPEN_METEO)).as("(005, FR-001) llamadas recibidas por Open-Meteo")
                .isEqualTo(PER_MINUTE);
        assertThat(maxInAnyPeriod(starts(OPEN_METEO), MINUTE)).isLessThanOrEqualTo(PER_MINUTE);
        // 3 créditos por identificación: nunca más de 12 en la hora.
        assertThat(providers.arrivals(GEONAMES) * 3).as("(005, FR-002) créditos de GeoNames")
                .isLessThanOrEqualTo(LOCATIONS_PER_HOUR * 3);
    }

    @ParameterizedTest(name = "simultáneas = {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("10 veces el tope de GeoNames: solo caben las identificaciones del tope (005, FR-002, SC-001)")
    void tenTimesTheGeoNamesLimitNeverExceedsIt(boolean simultaneous) {
        List<Op> demand = cycle(10 * LOCATIONS_PER_HOUR, Op.LOCATION);

        List<Reply> replies = simultaneous ? simultaneously(demand, LOCATIONS_PER_HOUR) : sequentially(demand);

        assertOnlyServedOrBusy(replies);
        assertThat(served(replies)).isEqualTo(LOCATIONS_PER_HOUR);
        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-002) identificaciones recibidas por GeoNames")
                .isEqualTo(LOCATIONS_PER_HOUR);
        // Cada identificación gasta además una llamada de Open-Meteo.
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(LOCATIONS_PER_HOUR);
    }

    @Test
    @DisplayName("El tope por hora de Open-Meteo rige entre minutos y se libera al salir el consumo (005, FR-001, FR-008)")
    void openMeteoHourLimitHoldsAcrossMinutes() {
        Instant start = clock.instant();

        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("minuto 0: el tope por minuto").isEqualTo(PER_MINUTE);
        clock.set(start.plusSeconds(61));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
        clock.set(start.plusSeconds(122));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
        clock.set(start.plusSeconds(183));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("el tope por hora: 40 en total")
                .isEqualTo(PER_HOUR - 3 * PER_MINUTE);

        clock.set(start.plusSeconds(3599));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("la primera tanda todavía está en la hora").isZero();

        clock.set(start.plusSeconds(3601));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("salió la primera tanda: vuelve a atenderse sola")
                .isEqualTo(PER_MINUTE);
        assertThat(maxInAnyPeriod(starts(OPEN_METEO), HOUR)).isLessThanOrEqualTo(PER_HOUR);
    }

    @Test
    @DisplayName("El tope por día de Open-Meteo rige entre horas y se libera al salir el consumo (005, FR-001, FR-008)")
    void openMeteoDayLimitHoldsAcrossHours() {
        Instant start = clock.instant();

        // Tres bloques separados más de una hora: el tope por hora no estorba, el diario sí.
        for (int block = 0; block < 2; block++) {
            Instant blockStart = start.plusSeconds(block * 3800L);
            clock.set(blockStart);
            assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
            clock.set(blockStart.plusSeconds(61));
            assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
            clock.set(blockStart.plusSeconds(122));
            assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
            clock.set(blockStart.plusSeconds(183));
            assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_HOUR - 3 * PER_MINUTE);
        }
        Instant lastBlock = start.plusSeconds(2 * 3800L);
        clock.set(lastBlock);
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("faltan 20 para los 100 del día").isEqualTo(PER_MINUTE);
        clock.set(lastBlock.plusSeconds(61));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_DAY - 2 * PER_HOUR - PER_MINUTE);
        clock.set(lastBlock.plusSeconds(122));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("tope diario alcanzado").isZero();

        clock.set(start.plus(Duration.ofHours(24)).minusSeconds(1));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("la primera tanda todavía está en el día").isZero();

        clock.set(start.plus(Duration.ofHours(24)).plusSeconds(1));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("salió la primera tanda: vuelve a atenderse sola")
                .isEqualTo(PER_MINUTE);
        assertThat(maxInAnyPeriod(starts(OPEN_METEO), Duration.ofHours(24))).isLessThanOrEqualTo(PER_DAY);
    }

    @Test
    @DisplayName("Los créditos de GeoNames por hora y por día se cuentan a 3 por identificación (005, FR-002, FR-008)")
    void geoNamesHourAndDayLimitsCountThreeCreditsPerLocation() {
        Instant start = clock.instant();

        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR + 1)).as("800 créditos en pequeño: 12 = 4 identificaciones")
                .isEqualTo(LOCATIONS_PER_HOUR);

        clock.set(start.plus(HOUR).plusSeconds(1));
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR + 1)).as("pasó la hora: vuelve a atenderse sola")
                .isEqualTo(LOCATIONS_PER_HOUR);

        clock.set(start.plus(HOUR.multipliedBy(2)).plusSeconds(2));
        assertThat(api.attemptLocations(1)).as("la hora está libre, pero el día llegó a 24 créditos").isZero();

        clock.set(start.plus(Duration.ofHours(24)).plusSeconds(1));
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR + 1)).as("salió la primera tanda del día")
                .isEqualTo(LOCATIONS_PER_HOUR);
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(3 * LOCATIONS_PER_HOUR);
        assertThat(maxInAnyPeriod(starts(GEONAMES), HOUR) * 3).isLessThanOrEqualTo(LOCATIONS_PER_HOUR * 3);
        assertThat(maxInAnyPeriod(starts(GEONAMES), Duration.ofHours(24)) * 3)
                .isLessThanOrEqualTo(LOCATIONS_PER_DAY * 3);
    }

    // =====================================================================================
    // El período de un consumo empieza cuando termina la llamada (FR-001, SC-001; research R1)
    // =====================================================================================

    @Test
    @DisplayName("Con GeoNames a 2 s y llamadas de hasta 4 s, Open-Meteo no recibe más que el tope en ningún período de 60 s (005, FR-001, SC-001)")
    void openMeteoNeverReceivesMoreThanTheLimitInAnySixtySecondsEvenWhenCallsAreSlow() {
        // GeoNames tarda 2 s dentro de la llamada, las directas hasta 4 s y /v1/get no tarda: la llamada
        // de Open-Meteo de una identificación llega 2 s después de su reserva.
        int[] directSeconds = {4, 0, 3, 1, 2};
        AtomicInteger direct = new AtomicInteger();
        providers.delays((target, path) -> target == GEONAMES
                ? Duration.ofSeconds(2)
                : path.equals(OPEN_METEO_GET)
                        ? Duration.ZERO
                        : Duration.ofSeconds(directSeconds[direct.getAndIncrement() % directSeconds.length]));
        Instant start = clock.instant();

        // 1. Las identificaciones que caben en el tope de GeoNames.
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR)).isEqualTo(LOCATIONS_PER_HOUR);
        // 2. Llamadas directas hasta llenar el tope de Open-Meteo.
        assertThat(api.attemptDirect(PER_MINUTE - LOCATIONS_PER_HOUR)).isEqualTo(PER_MINUTE - LOCATIONS_PER_HOUR);
        assertThat(api.attemptDirect(1)).as("el tope está lleno").isZero();
        // 3. Demanda continua mientras se cumplen los 60 s y después.
        Instant until = start.plusSeconds(170);
        for (int i = 0; clock.instant().isBefore(until); i++) {
            Reply reply = api.send(DIRECT[i % DIRECT.length]);
            if (reply.status() != 200) {
                assertBusy(reply);
            }
            clock.advance(Duration.ofSeconds(1));
        }

        List<Call> calls = providers.calls(OPEN_METEO);
        assertThat(calls.size()).as("(005, FR-008) al cumplirse el período se vuelve a atender sin intervención")
                .isGreaterThan(PER_MINUTE);
        assertThat(maxInAnyPeriod(calls.stream().map(Call::start).toList(), MINUTE))
                .as("(005, FR-001) llamadas en 60 s, contadas al empezar").isLessThanOrEqualTo(PER_MINUTE);
        assertThat(maxInAnyPeriod(calls.stream().map(Call::end).toList(), MINUTE))
                .as("(005, FR-001) llamadas en 60 s, contadas al terminar").isLessThanOrEqualTo(PER_MINUTE);
        assertThat(maxInAnyPeriod(calls.stream()
                        .map(call -> call.start().plus(Duration.between(call.start(), call.end()).dividedBy(2)))
                        .toList(), MINUTE))
                .as("(005, FR-001) llamadas en 60 s, contadas en medio").isLessThanOrEqualTo(PER_MINUTE);
    }

    // =====================================================================================
    // Nada queda retenido (FR-008)
    // =====================================================================================

    @Test
    @DisplayName("Tras éxitos, fallos, tiempos agotados y ubicaciones sin ciudad, al pasar el período vuelve el tope completo (005, FR-008)")
    void noConsumptionIsRetainedAfterAnyOutcome() {
        Instant start = clock.instant();

        // Éxitos y fallos del proveedor (cuentan igual: la llamada pudo contarse).
        assertThat(api.attemptDirect(3)).isEqualTo(3);
        providers.respondWith(OPEN_METEO, SimulatedProviders.reply(500, "{\"error\":true,\"reason\":\"x\"}", null));
        for (int i = 0; i < 3; i++) {
            assertStatus(api.send(DIRECT[i]), 502, "PROVIDER_UNAVAILABLE");
        }
        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());
        // Ubicación sin ciudad: reservó GeoNames y Open-Meteo, y no llegó a llamar a Open-Meteo.
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/nearby-empty.json", null));
        assertStatus(api.send(Op.LOCATION), 404, "NO_CITY_FOUND");
        // Tiempo agotado de GeoNames: la llamada espera hasta que el cliente se rinde.
        CountDownLatch silence = new CountDownLatch(1);
        providers.respondWith(GEONAMES, SimulatedProviders.holdThenOk(silence));
        try {
            assertStatus(api.send(Op.LOCATION), 504, "PROVIDER_TIMEOUT");
        } finally {
            silence.countDown();
        }
        providers.respondWith(GEONAMES, SimulatedProviders.ok());

        // Hasta ahora: 3 + 3 fallos + 1 sin ciudad + 1 tiempo agotado = 8 de 12. No se devuelve nada.
        assertThat(api.attemptDirect(PER_MINUTE)).as("(005, FR-001) lo consumido por fallos cuenta").isEqualTo(4);

        clock.set(start.plusSeconds(61));
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("pasado el período, el tope completo").isEqualTo(PER_MINUTE);

        // GeoNames: 6 créditos consumidos (dos identificaciones, una sin ciudad y otra con tiempo agotado).
        clock.set(start.plus(HOUR).plusSeconds(122));
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR + 1)).as("pasada la hora, los créditos completos")
                .isEqualTo(LOCATIONS_PER_HOUR);
    }

    // =====================================================================================
    // Cupo agotado: pausa de 60 s o de 15 min (FR-005)
    // =====================================================================================

    static Stream<Arguments> openMeteoNotices() {
        return Stream.of(
                Arguments.of("por minuto", SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"),
                        60),
                Arguments.of("por hora", SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"),
                        900),
                Arguments.of("por día", SimulatedProviders.fixture(429, "/openmeteo/error-429-daily.json", "86400"),
                        900),
                Arguments.of("otro 429", SimulatedProviders.reply(429, "{\"error\":true,\"reason\":\"Request rejected.\"}",
                        null), 900));
    }

    @ParameterizedTest(name = "cupo {0}: pausa de {2} s")
    @MethodSource("openMeteoNotices")
    @DisplayName("Open-Meteo informa cupo agotado: 60 s si es el del minuto y 15 min en los demás casos (005, FR-005)")
    void openMeteoQuotaNoticePausesTheProvider(String name, Behavior notice, int pauseSeconds) {
        Instant start = clock.instant();
        providers.respondWith(OPEN_METEO, notice);

        assertBusy(api.send(Op.SEARCH));
        assertThat(providers.arrivals(OPEN_METEO)).as("la petición que recibió el aviso llamó una vez").isEqualTo(1);
        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());

        boolean first = true;
        for (int checkpoint : checkpoints(pauseSeconds)) {
            clock.set(start.plusSeconds(checkpoint));
            int before = providers.arrivals(OPEN_METEO);
            for (Op op : DIRECT) {
                assertBusy(api.send(op));
            }
            if (first) {
                // Una operación con dos proveedores no llama a ninguno mientras uno está en pausa (FR-007).
                assertBusy(api.send(Op.LOCATION));
                assertThat(providers.arrivals(GEONAMES)).isZero();
                first = false;
            }
            assertThat(providers.arrivals(OPEN_METEO))
                    .as("(005, FR-005) a los %d s de la pausa de %d s no se llama", checkpoint, pauseSeconds)
                    .isEqualTo(before);
        }

        clock.set(start.plusSeconds(pauseSeconds + 1L));
        assertThat(api.attemptDirect(3)).as("(005, FR-008) terminada la pausa se atiende sin intervención")
                .isEqualTo(3);
    }

    @Test
    @DisplayName("\"Demasiadas peticiones simultáneas\" de Open-Meteo no es cupo agotado: 502 y sin pausa (005, FR-005)")
    void concurrentRequestsNoticeIsAProviderFailureWithoutPause() {
        providers.respondWith(OPEN_METEO, SimulatedProviders.fixture(429, "/openmeteo/error-429-concurrent.json", null));

        assertStatus(api.send(Op.SEARCH), 502, "PROVIDER_UNAVAILABLE");
        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());

        assertThat(api.attemptDirect(1)).as("no hubo pausa: se vuelve a llamar de inmediato").isEqualTo(1);
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(2);
    }

    static Stream<Arguments> geoNamesNotices() {
        return Stream.of(
                Arguments.of("18 (cupo diario)", SimulatedProviders.fixture(200, "/geonames/error-daily-limit.json", null)),
                Arguments.of("19 (cupo por hora)", SimulatedProviders.fixture(200, "/geonames/error-hourly-limit.json", null)),
                Arguments.of("20 (cupo semanal)", SimulatedProviders.fixture(200, "/geonames/error-weekly-limit.json", null)));
    }

    @ParameterizedTest(name = "código {0}")
    @MethodSource("geoNamesNotices")
    @DisplayName("GeoNames informa cupo agotado (códigos 18, 19 y 20): pausa de 15 min (005, FR-005)")
    void geoNamesQuotaNoticePausesTheProviderFifteenMinutes(String name, Behavior notice) {
        Instant start = clock.instant();
        providers.respondWith(GEONAMES, notice);

        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(1);
        assertThat(providers.arrivals(OPEN_METEO)).as("la identificación falló: no se llamó a Open-Meteo").isZero();
        providers.respondWith(GEONAMES, SimulatedProviders.ok());

        for (int checkpoint : checkpoints(900)) {
            clock.set(start.plusSeconds(checkpoint));
            assertBusy(api.send(Op.LOCATION));
            assertThat(providers.arrivals(GEONAMES))
                    .as("(005, FR-005) a los %d s de la pausa de 900 s no se llama", checkpoint).isEqualTo(1);
            assertThat(providers.arrivals(OPEN_METEO)).isZero();
        }

        clock.set(start.plusSeconds(901));
        assertThat(api.attemptLocations(1)).as("(005, FR-008) terminada la pausa se atiende sin intervención")
                .isEqualTo(1);
    }

    static Stream<Arguments> geoNamesOtherFailures() {
        return Stream.of(
                Arguments.of("10 (credencial inválida)", SimulatedProviders.fixture(401, "/geonames/error-invalid-user.json", null)),
                Arguments.of("24 (radio excesivo)", SimulatedProviders.fixture(200, "/geonames/error-radius.json", null)));
    }

    @ParameterizedTest(name = "código {0}")
    @MethodSource("geoNamesOtherFailures")
    @DisplayName("Los demás errores de GeoNames siguen siendo 502 y no inician una pausa (005, FR-005)")
    void otherGeoNamesErrorsAreProviderFailuresWithoutPause(String name, Behavior failure) {
        providers.respondWith(GEONAMES, failure);

        assertStatus(api.send(Op.LOCATION), 502, "PROVIDER_UNAVAILABLE");
        providers.respondWith(GEONAMES, SimulatedProviders.ok());

        assertThat(api.attemptLocations(1)).as("no hubo pausa: se vuelve a llamar de inmediato").isEqualTo(1);
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(2);
    }

    @Test
    @DisplayName("Si el cupo sigue agotado al terminar la pausa de Open-Meteo, empieza otra desde el nuevo aviso (005, FR-005)")
    void aRepeatedOpenMeteoNoticeStartsAnotherPause() {
        Instant start = clock.instant();
        providers.respondWith(OPEN_METEO,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));
        assertBusy(api.send(Op.SEARCH));

        clock.set(start.plusSeconds(61));
        assertBusy(api.send(Op.SEARCH));
        assertThat(providers.arrivals(OPEN_METEO)).as("terminada la primera pausa se llamó otra vez").isEqualTo(2);

        clock.set(start.plusSeconds(61 + 59));
        assertBusy(api.send(Op.SEARCH));
        assertThat(providers.arrivals(OPEN_METEO)).as("la pausa nueva cuenta desde el segundo aviso").isEqualTo(2);

        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());
        clock.set(start.plusSeconds(61 + 61));
        assertThat(api.attemptDirect(1)).isEqualTo(1);
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(3);
    }

    @Test
    @DisplayName("Si el cupo sigue agotado al terminar la pausa de GeoNames, empieza otra de 15 min (005, FR-005)")
    void aRepeatedGeoNamesNoticeStartsAnotherPause() {
        Instant start = clock.instant();
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/error-hourly-limit.json", null));
        assertBusy(api.send(Op.LOCATION));

        clock.set(start.plusSeconds(901));
        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(2);

        clock.set(start.plusSeconds(901 + 899));
        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(GEONAMES)).as("la pausa nueva cuenta desde el segundo aviso").isEqualTo(2);

        providers.respondWith(GEONAMES, SimulatedProviders.ok());
        clock.set(start.plusSeconds(901 + 901));
        assertThat(api.attemptLocations(1)).isEqualTo(1);
    }

    @Test
    @DisplayName("El aviso de Open-Meteo recibido al completar una ubicación pausa todo Open-Meteo (005, FR-005, FR-007)")
    void aNoticeFromOpenMeteoDuringALocationPausesTheWholeProvider() {
        Instant start = clock.instant();
        providers.respondWith(OPEN_METEO, OPEN_METEO_GET,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));

        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(1);
        providers.respondWith(OPEN_METEO, OPEN_METEO_GET, SimulatedProviders.ok());

        clock.set(start.plusSeconds(30));
        int openMeteo = providers.arrivals(OPEN_METEO);
        assertBusy(api.send(Op.SEARCH));
        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(openMeteo);
        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-007) con Open-Meteo en pausa no se llama a GeoNames")
                .isEqualTo(1);
    }

    // =====================================================================================
    // Qué operaciones alcanza la saturación (FR-006, FR-007)
    // =====================================================================================

    @Test
    @DisplayName("Con GeoNames en pausa, la búsqueda, el clima y el pronóstico siguen funcionando (005, FR-006)")
    void geoNamesPauseDoesNotAffectTheOperationsThatDoNotUseIt() {
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/error-daily-limit.json", null));
        assertBusy(api.send(Op.LOCATION));

        for (Op op : DIRECT) {
            assertThat(api.send(op).status()).as("(005, FR-006) %s con GeoNames en pausa", op).isEqualTo(200);
        }
        assertBusy(api.send(Op.LOCATION));
    }

    @Test
    @DisplayName("Con GeoNames saturado, la ubicación no llama a ninguno de los dos y no consume de Open-Meteo (005, FR-007)")
    void locationWithGeoNamesAtItsLimitCallsNeitherProvider() {
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR)).isEqualTo(LOCATIONS_PER_HOUR);
        int geoNames = providers.arrivals(GEONAMES);
        int openMeteo = providers.arrivals(OPEN_METEO);

        assertBusy(api.send(Op.LOCATION));

        assertThat(providers.arrivals(GEONAMES)).isEqualTo(geoNames);
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(openMeteo);
        // Todo o nada: el rechazo no reservó el 1 de Open-Meteo, que sigue disponible.
        assertThat(api.attemptDirect(PER_MINUTE)).as("(005, FR-007) lo que quedaba de Open-Meteo")
                .isEqualTo(PER_MINUTE - LOCATIONS_PER_HOUR);
    }

    @Test
    @DisplayName("Con Open-Meteo en su tope, la ubicación no llama a ninguno de los dos y no consume de GeoNames (005, FR-007)")
    void locationWithOpenMeteoAtItsLimitCallsNeitherProvider() {
        Instant start = clock.instant();
        assertThat(api.attemptDirect(PER_MINUTE)).isEqualTo(PER_MINUTE);

        assertBusy(api.send(Op.LOCATION));

        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-007) GeoNames no recibe llamadas").isZero();
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(PER_MINUTE);
        // Todo o nada: el rechazo no reservó los 3 créditos de GeoNames.
        clock.set(start.plusSeconds(61));
        assertThat(api.attemptLocations(LOCATIONS_PER_HOUR + 1)).as("(005, FR-007) los créditos completos")
                .isEqualTo(LOCATIONS_PER_HOUR);
    }

    // =====================================================================================
    // Qué consume (FR-001)
    // =====================================================================================

    @Test
    @DisplayName("Una petición inválida no consume, ni siquiera con el servicio saturado, donde prevalece el 400 (005, FR-001, FR-009)")
    void invalidRequestsConsumeNothingAndWinOverSaturation() throws Exception {
        for (int i = 0; i < 3 * PER_MINUTE; i++) {
            for (MockHttpServletRequestBuilder request : invalidRequests()) {
                assertStatus(reply(request), 400, "INVALID_REQUEST");
            }
        }
        assertThat(providers.arrivals(OPEN_METEO) + providers.arrivals(GEONAMES)).isZero();
        assertThat(api.attemptDirect(PER_MINUTE + 1)).as("el tope sigue entero").isEqualTo(PER_MINUTE);

        // Con Open-Meteo saturado, una petición inválida sigue siendo inválida (FR-080 de la spec).
        for (MockHttpServletRequestBuilder request : invalidRequests()) {
            assertStatus(reply(request), 400, "INVALID_REQUEST");
        }
        assertBusy(api.send(Op.SEARCH));
    }

    @Test
    @DisplayName("Una llamada fallida consume, y no se devuelve consumo (005, FR-001)")
    void failedCallsConsumeTheLimit() {
        providers.respondWith(OPEN_METEO, SimulatedProviders.reply(500, "{\"error\":true,\"reason\":\"x\"}", null));
        for (int i = 0; i < PER_MINUTE; i++) {
            assertStatus(api.send(DIRECT[i % DIRECT.length]), 502, "PROVIDER_UNAVAILABLE");
        }
        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());

        assertBusy(api.send(Op.SEARCH));
        assertThat(providers.arrivals(OPEN_METEO)).isEqualTo(PER_MINUTE);

        // GeoNames igual: una identificación fallida gasta sus 3 créditos.
        providers.respondWith(GEONAMES, SimulatedProviders.reply(500, "{}", null));
        clock.advance(Duration.ofSeconds(61));
        for (int i = 0; i < LOCATIONS_PER_HOUR; i++) {
            assertStatus(api.send(Op.LOCATION), 502, "PROVIDER_UNAVAILABLE");
        }
        providers.respondWith(GEONAMES, SimulatedProviders.ok());
        assertBusy(api.send(Op.LOCATION));
        assertThat(providers.arrivals(GEONAMES)).isEqualTo(LOCATIONS_PER_HOUR);
    }

    // =====================================================================================
    // Velocidad del rechazo (SC-003)
    // =====================================================================================

    @Test
    @DisplayName("El rechazo por saturación se responde en menos de 500 ms, por tope y por pausa (005, SC-003)")
    void rejectionsAreFast() {
        // Tope alcanzado.
        assertThat(api.attemptDirect(PER_MINUTE)).isEqualTo(PER_MINUTE);
        assertThat(slowestRejection(Op.SEARCH, Op.CURRENT, Op.FORECAST, Op.LOCATION))
                .as("(005, SC-003) rechazo por tope").isLessThan(Duration.ofMillis(500));

        // Pausa por cupo agotado.
        clock.advance(Duration.ofHours(25));
        providers.respondWith(OPEN_METEO, SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"));
        assertBusy(api.send(Op.SEARCH));
        providers.respondWith(OPEN_METEO, SimulatedProviders.ok());
        assertThat(slowestRejection(Op.SEARCH, Op.CURRENT, Op.FORECAST, Op.LOCATION))
                .as("(005, SC-003) rechazo por pausa").isLessThan(Duration.ofMillis(500));
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** Tiempo real del rechazo más lento, tras calentar cada operación. */
    private Duration slowestRejection(Op... operations) {
        for (Op op : operations) {
            for (int i = 0; i < 3; i++) {
                assertBusy(api.send(op));
            }
        }
        Duration slowest = Duration.ZERO;
        for (int i = 0; i < 10; i++) {
            for (Op op : operations) {
                long began = System.nanoTime();
                Reply reply = api.send(op);
                Duration took = Duration.ofNanos(System.nanoTime() - began);
                assertBusy(reply);
                slowest = took.compareTo(slowest) > 0 ? took : slowest;
            }
        }
        return slowest;
    }

    private static List<MockHttpServletRequestBuilder> invalidRequests() {
        return List.of(
                get("/api/v1/cities").param("query", "ab"),
                get("/api/v1/current-weather").param("latitude", "91").param("longitude", "0"),
                get("/api/v1/daily-forecast").param("latitude", "0").param("longitude", "181"),
                post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":91,\"longitude\":0}"));
    }

    private Reply reply(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request).andReturn().getResponse();
        return new Reply(response.getStatus(), response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Instantes de control dentro de una pausa: justo después, antes del final y los intermedios. */
    private static List<Integer> checkpoints(int pauseSeconds) {
        TreeSet<Integer> points = new TreeSet<>(List.of(1, 59, 61, pauseSeconds - 1));
        points.removeIf(point -> point >= pauseSeconds);
        return new ArrayList<>(points);
    }

    private List<Reply> sequentially(List<Op> demand) {
        return demand.stream().map(api::send).toList();
    }

    /**
     * Todas las peticiones a la vez, sin esperas: se sueltan juntas con un cerrojo de salida y las
     * llamadas de Open-Meteo que se admiten quedan retenidas en el proveedor hasta que todas las
     * rechazadas han respondido. Así, el consumo en curso es el máximo posible mientras se decide el
     * resto, y no hay temporizadores: la prueba espera hechos (cuántas respuestas de saturación
     * llegaron).
     */
    private List<Reply> simultaneously(List<Op> demand, int expectedServed) {
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch rejected = new CountDownLatch(demand.size() - expectedServed);
        providers.respondWith(OPEN_METEO, "/v1/search", SimulatedProviders.holdThenOk(release));
        providers.respondWith(OPEN_METEO, "/v1/forecast", SimulatedProviders.holdThenOk(release));
        boolean allRejectionsArrived;
        List<Reply> replies = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Reply>> futures = new ArrayList<>();
            for (Op op : demand) {
                futures.add(pool.submit(() -> {
                    go.await();
                    Reply reply = api.send(op);
                    if (reply.status() == 503) {
                        rejected.countDown();
                    }
                    return reply;
                }));
            }
            go.countDown();
            try {
                // Solo es el límite para que un fallo no cuelgue la prueba; en el caso correcto
                // la espera termina en cuanto llega la última respuesta de saturación.
                allRejectionsArrived = rejected.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } finally {
                release.countDown();
            }
            for (Future<Reply> future : futures) {
                try {
                    replies.add(future.get());
                } catch (InterruptedException | ExecutionException e) {
                    throw new IllegalStateException("Una petición simultánea no respondió", e);
                }
            }
        }
        assertThat(allRejectionsArrived)
                .as("(005, SC-001) con demandas simultáneas se esperaban %d rechazos y los proveedores "
                                + "recibieron %d llamadas de Open-Meteo y %d de GeoNames (el tope admite %d peticiones)",
                        demand.size() - expectedServed, providers.arrivals(OPEN_METEO),
                        providers.arrivals(GEONAMES), expectedServed)
                .isTrue();
        return replies;
    }

    private static void assertOnlyServedOrBusy(List<Reply> replies) {
        for (Reply reply : replies) {
            if (reply.status() != 200) {
                assertBusy(reply);
            }
        }
    }

    private static long served(List<Reply> replies) {
        return replies.stream().filter(reply -> reply.status() == 200).count();
    }

    private static List<Instant> starts(SimulatedProviders.Target target) {
        return providers.calls(target).stream().map(Call::start).toList();
    }
}
