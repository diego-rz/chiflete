package ar.chiflete.weather.observability;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static ar.chiflete.weather.usage.UsageTestSupport.assertBusy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.usage.UsageTestSupport;
import ar.chiflete.weather.usage.UsageTestSupport.Op;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;

/**
 * Lo que se registra y se mide cuando una petición válida se rechaza por saturación, y que nada de
 * lo añadido por 005 filtra datos del usuario (005, US1).
 *
 * <p>Los topes se reducen por configuración a 2 llamadas por minuto en Open-Meteo y una
 * identificación por hora en GeoNames.
 */
@SpringBootTest(properties = {
        "chiflete.limits.open-meteo.per-minute=2",
        "chiflete.limits.geonames.per-hour=3"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BusyObservabilityTest {

    private static final String METRIC = "chiflete.requests.busy";

    // Datos que no pueden aparecer en ningún registro, métrica ni cuerpo.
    private static final String SEARCH_TEXT = "Zqxwvtext";
    private static final String USERNAME = "usuario-ocupado-zz";
    private static final String LOCATION_BODY = "{\"latitude\":-31.43777,\"longitude\":-64.21999}";
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String FORWARDED_FOR = "203.0.113.77";
    private static final String FORWARDED = "for=198.51.100.23;proto=http";
    private static final String FORWARDED_ADDRESS = "198.51.100.23";
    private static final String REMOTE_ADDRESS = "192.0.2.55";
    private static final List<String> PROVIDER_TEXTS = List.of("request limit exceeded", "credits for demo");

    private static SimulatedProviders providers;

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    MeterRegistry registry;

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
        providers.register(properties, USERNAME);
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
    // La métrica (FR-055)
    // =====================================================================================

    static Stream<String[]> combinations() {
        return Stream.of(
                new String[] {"open_meteo", "limit_reached"}, new String[] {"open_meteo", "quota_exhausted"},
                new String[] {"geonames", "limit_reached"}, new String[] {"geonames", "quota_exhausted"});
    }

    @Test
    @Order(1)
    @DisplayName("chiflete.requests.busy existe con 0 para cada proveedor y motivo desde el arranque (005, FR-055)")
    void busyMetricExistsWithZeroAtStartup() {
        combinations().forEach(combination -> {
            Counter counter = registry.find(METRIC).tag("provider", combination[0]).tag("reason", combination[1])
                    .counter();
            assertThat(counter).as("(005, FR-055) %s provider=%s reason=%s", METRIC, combination[0], combination[1])
                    .isNotNull();
            assertThat(counter.count()).isZero();
        });
    }

    @Test
    @DisplayName("El contador aumenta en uno por petición rechazada por tope, en el proveedor que la causa (005, FR-055)")
    void busyMetricCountsEachRejectionByLimit() {
        // Las pruebas comparten el registro de métricas: se mide lo que cambia, no el valor absoluto.
        double before = busy("open_meteo", "limit_reached");
        double openMeteoQuota = busy("open_meteo", "quota_exhausted");
        double geoNamesQuota = busy("geonames", "quota_exhausted");
        double geoNamesLimit = busy("geonames", "limit_reached");
        assertThat(api.attemptDirect(2)).isEqualTo(2);

        assertBusy(api.send(Op.SEARCH));
        assertBusy(api.send(Op.CURRENT));
        assertBusy(api.send(Op.FORECAST));

        assertThat(busy("open_meteo", "limit_reached") - before).as("(005, FR-055) tres rechazos").isEqualTo(3);
        assertThat(busy("open_meteo", "quota_exhausted") - openMeteoQuota).isZero();
        assertThat(busy("geonames", "limit_reached") - geoNamesLimit).isZero();
        assertThat(busy("geonames", "quota_exhausted") - geoNamesQuota).isZero();

        // La ubicación con GeoNames al tope: cuenta GeoNames.
        clock.advance(Duration.ofSeconds(61));
        double geoNamesBefore = busy("geonames", "limit_reached");
        assertThat(api.attemptLocations(1)).isEqualTo(1);
        assertBusy(api.send(Op.LOCATION));
        assertBusy(api.send(Op.LOCATION));
        assertThat(busy("geonames", "limit_reached") - geoNamesBefore).isEqualTo(2);
        assertThat(busy("open_meteo", "limit_reached") - before).as("la ubicación no contó a Open-Meteo")
                .isEqualTo(3);
    }

    @Test
    @DisplayName("Con los dos proveedores al tope, la ubicación cuenta un solo rechazo, el de GeoNames (005, FR-055)")
    void locationWithBothProvidersAtTheLimitCountsOnceByGeoNames() {
        double geoNames = busy("geonames", "limit_reached");
        double openMeteo = busy("open_meteo", "limit_reached");
        assertThat(api.attemptLocations(1)).isEqualTo(1);
        assertThat(api.attemptDirect(1)).isEqualTo(1);

        assertBusy(api.send(Op.LOCATION));

        assertThat(busy("geonames", "limit_reached") - geoNames).isEqualTo(1);
        assertThat(busy("open_meteo", "limit_reached") - openMeteo).isZero();
    }

    @Test
    @DisplayName("El aviso de cupo agotado y las peticiones de la pausa cuentan como quota_exhausted (005, FR-055)")
    void busyMetricCountsQuotaExhaustedByProvider() {
        double openMeteo = busy("open_meteo", "quota_exhausted");
        providers.respondWith(OPEN_METEO,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"));
        assertBusy(api.send(Op.SEARCH));
        assertBusy(api.send(Op.CURRENT));
        assertBusy(api.send(Op.FORECAST));
        assertThat(busy("open_meteo", "quota_exhausted") - openMeteo).as("(005, FR-055) el aviso y dos de la pausa")
                .isEqualTo(3);

        clock.advance(Duration.ofHours(25));
        double geoNames = busy("geonames", "quota_exhausted");
        double geoNamesLimit = busy("geonames", "limit_reached");
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/error-daily-limit.json", null));
        assertBusy(api.send(Op.LOCATION));
        assertBusy(api.send(Op.LOCATION));
        assertThat(busy("geonames", "quota_exhausted") - geoNames).isEqualTo(2);
        assertThat(busy("geonames", "limit_reached") - geoNamesLimit).as("no es un tope alcanzado").isZero();
    }

    // =====================================================================================
    // El registro (FR-054)
    // =====================================================================================

    @Test
    @DisplayName("El rechazo por tope de Open-Meteo se registra con SERVICE_BUSY, el proveedor y el motivo (005, FR-054)")
    void openMeteoLimitRejectionIsLogged(CapturedOutput output) {
        assertThat(api.attemptDirect(2)).isEqualTo(2);

        assertBusy(api.send(Op.SEARCH));
        assertBusy(api.send(Op.CURRENT));
        assertBusy(api.send(Op.FORECAST));

        assertBusyLogged(output, "SEARCH", "open[_ -]?meteo", "limit[_ -]?reached");
        assertBusyLogged(output, "CURRENT_WEATHER", "open[_ -]?meteo", "limit[_ -]?reached");
        assertBusyLogged(output, "DAILY_FORECAST", "open[_ -]?meteo", "limit[_ -]?reached");
    }

    @Test
    @DisplayName("El rechazo de la ubicación por el tope de GeoNames se registra con el proveedor y el motivo (005, FR-054)")
    void geoNamesLimitRejectionIsLogged(CapturedOutput output) {
        assertThat(api.attemptLocations(1)).isEqualTo(1);

        assertBusy(api.send(Op.LOCATION));

        assertBusyLogged(output, "NEAREST_CITY", "geo[_ -]?names", "limit[_ -]?reached");
    }

    @Test
    @DisplayName("El rechazo por cupo agotado se registra con el proveedor y el motivo (005, FR-054)")
    void quotaExhaustedRejectionIsLogged(CapturedOutput output) {
        providers.respondWith(OPEN_METEO,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));
        assertBusy(api.send(Op.SEARCH));
        assertBusy(api.send(Op.SEARCH));
        assertBusyLogged(output, "SEARCH", "open[_ -]?meteo", "quota[_ -]?exhausted");

        clock.advance(Duration.ofHours(25));
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/error-weekly-limit.json", null));
        assertBusy(api.send(Op.LOCATION));
        assertBusyLogged(output, "NEAREST_CITY", "geo[_ -]?names", "quota[_ -]?exhausted");
    }

    @Test
    @DisplayName("Una petición rechazada por saturación no se registra con nivel de error (005, FR-054)")
    void busyRejectionsAreNotLoggedAsErrors(CapturedOutput output) {
        assertThat(api.attemptDirect(2)).isEqualTo(2);
        assertBusy(api.send(Op.SEARCH));

        assertThat(busyLines(output)).isNotEmpty().noneMatch(line -> line.contains("\"level\":\"ERROR\""));
    }

    // =====================================================================================
    // Privacidad (FR-053, SC-009)
    // =====================================================================================

    @Test
    @DisplayName("Ni el texto buscado, ni la ubicación, ni la credencial, ni las cabeceras del cliente aparecen en registros, métricas ni cuerpos (005, FR-053, SC-009)")
    void nothingFromTheUserOrTheCredentialLeaks(CapturedOutput output) throws Exception {
        List<String> bodies = new ArrayList<>();

        // Atendidas y rechazadas por tope, con las cabeceras y la dirección del cliente conocidas.
        for (int i = 0; i < 4; i++) {
            bodies.add(withClientData(get("/api/v1/cities").param("query", SEARCH_TEXT)));
            bodies.add(withClientData(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                    .content(LOCATION_BODY)));
            bodies.add(withClientData(get("/api/v1/current-weather").param("latitude", "-31.40").param("longitude",
                    "-64.18")));
            bodies.add(withClientData(get("/api/v1/daily-forecast").param("latitude", "-31.40").param("longitude",
                    "-64.18")));
        }
        // Rechazadas por cupo agotado: el texto que informa el proveedor tampoco sale (research R2).
        clock.advance(Duration.ofHours(25));
        providers.respondWith(GEONAMES, SimulatedProviders.fixture(200, "/geonames/error-hourly-limit.json", null));
        for (int i = 0; i < 2; i++) {
            bodies.add(withClientData(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                    .content(LOCATION_BODY)));
        }
        clock.advance(Duration.ofHours(25));
        providers.respondWith(OPEN_METEO,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));
        for (int i = 0; i < 2; i++) {
            bodies.add(withClientData(get("/api/v1/cities").param("query", SEARCH_TEXT)));
        }

        assertThat(busyLines(output)).as("hubo rechazos registrados").isNotEmpty();
        List<String> secrets = new ArrayList<>(List.of(SEARCH_TEXT, USERNAME, FORWARDED_FOR, FORWARDED_ADDRESS,
                REMOTE_ADDRESS));
        secrets.addAll(LOCATION_TRACES);
        secrets.addAll(PROVIDER_TEXTS);

        // Sin la marca de tiempo de cada línea (segundos con fracción): una hora como ...:31.441Z
        // contiene "31.44" sin que haya ninguna filtración. El resto de la línea se compara entera.
        String logs = output.getAll().replaceAll("\"@timestamp\":\"[^\"]*\"", "\"@timestamp\":\"\"")
                .toLowerCase();
        for (String secret : secrets) {
            assertThat(logs).as("(005, FR-053) registros sin '%s'", secret).doesNotContain(secret.toLowerCase());
        }
        String metrics = registry.getMeters().stream().map(BusyObservabilityTest::describe).reduce("", String::concat)
                .toLowerCase();
        for (String secret : secrets) {
            assertThat(metrics).as("(005, FR-053) métricas sin '%s'", secret).doesNotContain(secret.toLowerCase());
        }
        for (String body : bodies) {
            for (String secret : secrets) {
                assertThat(body.toLowerCase()).as("(005, FR-053) cuerpo sin '%s'", secret)
                        .doesNotContain(secret.toLowerCase());
            }
        }
        assertThat(bodies).as("el recorrido incluyó rechazos").anyMatch(body -> body.contains("SERVICE_BUSY"));
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    private String withClientData(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mvc.perform(request
                        .header("X-Forwarded-For", FORWARDED_FOR)
                        .header("Forwarded", FORWARDED)
                        .with(servletRequest -> {
                            servletRequest.setRemoteAddr(REMOTE_ADDRESS);
                            return servletRequest;
                        }))
                .andReturn().getResponse();
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    private double busy(String provider, String reason) {
        Counter counter = registry.find(METRIC).tag("provider", provider).tag("reason", reason).counter();
        assertThat(counter).as("(005, FR-055) falta %s provider=%s reason=%s", METRIC, provider, reason).isNotNull();
        return counter.count();
    }

    private static List<String> busyLines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("\"outcome\":\"SERVICE_BUSY\"")).toList();
    }

    /** Alguna línea del registro del rechazo lleva la operación, el proveedor y el motivo. */
    private static void assertBusyLogged(CapturedOutput output, String operation, String providerPattern,
            String reasonPattern) {
        Pattern provider = Pattern.compile("\"provider\":\"(?i:" + providerPattern + ")\"");
        Pattern reason = Pattern.compile("\"reason\":\"(?i:" + reasonPattern + ")\"");
        assertThat(busyLines(output))
                .as("(005, FR-054) registro de SERVICE_BUSY de %s con proveedor %s y motivo %s", operation,
                        providerPattern, reasonPattern)
                .anyMatch(line -> line.contains("\"operation\":\"" + operation + "\"")
                        && provider.matcher(line).find() && reason.matcher(line).find());
    }

    private static String describe(Meter meter) {
        StringBuilder text = new StringBuilder(meter.getId().getName());
        for (Tag tag : meter.getId().getTags()) {
            text.append(' ').append(tag.getKey()).append('=').append(tag.getValue());
        }
        return text.append('\n').toString();
    }
}
