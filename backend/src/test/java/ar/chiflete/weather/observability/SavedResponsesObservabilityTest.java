package ar.chiflete.weather.observability;

import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.ProviderBodies;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.support.SimulatedProviders.Behavior;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;

/**
 * Lo que se registra y se mide de las respuestas guardadas, y que lo guardado no lleva nada de nadie
 * (005, US8): la línea de cada petición de clima y de pronóstico dice si se atendió con lo guardado
 * (FR-072), {@code chiflete.responses} cuenta por dato y origen sin coordenadas ni nombres (FR-073), y
 * ni el texto buscado, ni la ubicación, ni las direcciones, ni la credencial salen en registros, métricas
 * ni cuerpos, tampoco cuando la segunda consulta se sirve de lo guardado (FR-053, FR-070).
 *
 * <p>El proveedor es un {@code HttpServer} local y el tiempo, un {@link MutableClock}. Cada prueba
 * empieza avanzando el reloj más de 24 horas y usa ciudades propias: las respuestas guardadas y las
 * métricas se comparten entre las pruebas de esta clase, así que se miden las diferencias.
 */
@SpringBootTest(properties = {
        // Un valor propio da a esta clase su propio contexto, con sus propias respuestas guardadas.
        "chiflete.limits.open-meteo.per-minute=2000"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SavedResponsesObservabilityTest {

    private static final String METRIC = "chiflete.responses";
    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");

    // Datos que no pueden aparecer en ningún registro, métrica ni cuerpo.
    private static final String SEARCH_TEXT = "Zqxwvtext";
    private static final String USERNAME = "usuario-guardado-zz";
    private static final String LOCATION_BODY = "{\"latitude\":-31.43777,\"longitude\":-64.21999}";
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String FIRST_FORWARDED_FOR = "203.0.113.77";
    private static final String FIRST_FORWARDED = "198.51.100.23";
    private static final String FIRST_REMOTE = "192.0.2.55";
    private static final String SECOND_FORWARDED_FOR = "203.0.113.200";
    private static final String SECOND_REMOTE = "192.0.2.99";
    private static final String FIRST_AGENT = "agente-zz-primero";
    private static final String SECOND_AGENT = "agente-zz-segundo";
    private static final String FIRST_COOKIE = "sesion=zz-primera-123";
    private static final String SECOND_COOKIE = "sesion=zz-segunda-456";

    private static final AtomicInteger FRESH = new AtomicInteger();
    private static SimulatedProviders providers;

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    MeterRegistry registry;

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
        // Más de 24 h: ni lo guardado, ni el consumo, ni las pausas de las pruebas anteriores siguen vigentes.
        clock.advance(Duration.ofHours(25));
        providers.useClock(clock);
        providers.reset();
        providers.respondWith(OPEN_METEO, "/v1/forecast", fresh());
    }

    /** Clima y pronóstico con la hora del reloj de pruebas (las capturas tienen fechas del pasado). */
    private Behavior fresh() {
        return (exchange, okBody) -> {
            String query = exchange.getRequestURI().getRawQuery();
            Instant now = clock.instant();
            String body = query != null && query.contains("daily=")
                    ? ProviderBodies.forecast(CORDOBA, now)
                    : ProviderBodies.weather(now, Duration.ofMinutes(10));
            SimulatedProviders.reply(200, body, null).respond(exchange, okBody);
        };
    }

    /** Una ciudad que ninguna otra prueba usa. */
    private static String[] freshCity() {
        int n = FRESH.getAndIncrement();
        return new String[] {String.format(Locale.ROOT, "%.2f", 61 + n * 0.01), "10.25"};
    }

    private String fetch(String path, String[] city) throws Exception {
        MvcResult result = mvc.perform(get(path).param("latitude", city[0]).param("longitude", city[1])).andReturn();
        assertThat(result.getResponse().getStatus()).as("%s %s,%s", path, city[0], city[1]).isEqualTo(200);
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static final String WEATHER = "/api/v1/current-weather";
    private static final String FORECAST = "/api/v1/daily-forecast";

    // =====================================================================================
    // La métrica (FR-073)
    // =====================================================================================

    @Test
    @Order(1)
    @DisplayName("chiflete.responses existe con 0 para cada dato y origen desde el arranque (005, FR-073)")
    void responsesMetricExistsWithZeroAtStartup() {
        for (String data : List.of("current_weather", "daily_forecast")) {
            for (String source : List.of("saved", "provider")) {
                Counter counter = registry.find(METRIC).tag("data", data).tag("source", source).counter();
                assertThat(counter).as("(005, FR-073) falta %s data=%s source=%s", METRIC, data, source).isNotNull();
                assertThat(counter.count()).as("(005, FR-073) %s %s al arrancar", data, source).isZero();
            }
        }
    }

    @Test
    @DisplayName("Cada petición cuenta en su dato y su origen: la primera, del proveedor; las demás, de lo guardado (005, FR-073)")
    void eachRequestIsCountedByDataKindAndSource() throws Exception {
        String[] city = freshCity();
        double weatherProvider = count("current_weather", "provider");
        double weatherSaved = count("current_weather", "saved");
        double forecastProvider = count("daily_forecast", "provider");
        double forecastSaved = count("daily_forecast", "saved");

        fetch(WEATHER, city);
        assertThat(count("current_weather", "provider") - weatherProvider).as("(005, FR-073) clima del proveedor")
                .isEqualTo(1);
        assertThat(count("current_weather", "saved") - weatherSaved).isZero();
        fetch(WEATHER, city);
        fetch(WEATHER, city);
        assertThat(count("current_weather", "provider") - weatherProvider).isEqualTo(1);
        assertThat(count("current_weather", "saved") - weatherSaved).as("(005, FR-073) clima de lo guardado")
                .isEqualTo(2);
        assertThat(count("daily_forecast", "provider") - forecastProvider).as("el pronóstico no se movió").isZero();
        assertThat(count("daily_forecast", "saved") - forecastSaved).isZero();

        fetch(FORECAST, city);
        fetch(FORECAST, city);
        assertThat(count("daily_forecast", "provider") - forecastProvider).as("(005, FR-073) pronóstico del proveedor")
                .isEqualTo(1);
        assertThat(count("daily_forecast", "saved") - forecastSaved).as("(005, FR-073) pronóstico de lo guardado")
                .isEqualTo(1);
        assertThat(count("current_weather", "provider") - weatherProvider).isEqualTo(1);
        assertThat(count("current_weather", "saved") - weatherSaved).isEqualTo(2);
    }

    @Test
    @DisplayName("Una petición que falla no cuenta como respuesta del proveedor ni de lo guardado (005, FR-073)")
    void aFailureIsNotCountedAsAResponse() throws Exception {
        String[] city = freshCity();
        double before = total();
        providers.respondWith(OPEN_METEO, "/v1/forecast", SimulatedProviders.reply(500, "{\"error\":true}", null));

        assertThat(mvc.perform(get(WEATHER).param("latitude", city[0]).param("longitude", city[1])).andReturn()
                .getResponse().getStatus()).isEqualTo(502);
        assertThat(mvc.perform(get(FORECAST).param("latitude", city[0]).param("longitude", city[1])).andReturn()
                .getResponse().getStatus()).isEqualTo(502);

        assertThat(total() - before).as("(005, FR-073) un fallo no es una respuesta").isZero();
        providers.respondWith(OPEN_METEO, "/v1/forecast", fresh());
        double providerBefore = count("current_weather", "provider");
        fetch(WEATHER, city);
        assertThat(count("current_weather", "provider") - providerBefore).isEqualTo(1);
    }

    @Test
    @DisplayName("La búsqueda y la identificación por ubicación no cuentan: no se guardan (005, FR-073, FR-062)")
    void searchAndLocationAreNotCounted() throws Exception {
        double before = total();

        assertThat(mvc.perform(get("/api/v1/cities").param("query", "cordoba")).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        assertThat(mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                .content(LOCATION_BODY)).andReturn().getResponse().getStatus()).isEqualTo(200);

        assertThat(total() - before).as("(005, FR-073) solo el clima y el pronóstico se cuentan").isZero();
    }

    @Test
    @DisplayName("La métrica lleva solo el dato y el origen: ni coordenadas ni nombres de ciudad (005, FR-073, FR-053)")
    void theMetricCarriesNeitherCoordinatesNorCityNames() throws Exception {
        String[] city = freshCity();
        fetch(WEATHER, city);
        fetch(WEATHER, city);
        fetch(FORECAST, city);
        fetch(FORECAST, city);

        Collection<Meter> responses = registry.find(METRIC).meters();
        assertThat(responses).as("(005, FR-073) las cuatro combinaciones").hasSize(4);
        for (Meter meter : responses) {
            Set<String> names = new TreeSet<>();
            meter.getId().getTags().forEach(tag -> names.add(tag.getKey()));
            assertThat(names).as("(005, FR-073) etiquetas de %s", meter.getId()).containsExactly("data", "source");
            assertThat(meter.getId().getTag("data")).isIn("current_weather", "daily_forecast");
            assertThat(meter.getId().getTag("source")).isIn("saved", "provider");
        }

        String everything = describeAll();
        assertThat(everything).as("(005, FR-053) ninguna métrica lleva las coordenadas de la ciudad")
                .doesNotContain(city[0]).doesNotContain(city[1]);
        assertThat(everything.toLowerCase(Locale.ROOT)).as("(005, FR-053) ni su nombre")
                .doesNotContain("córdoba").doesNotContain("cordoba");
    }

    // =====================================================================================
    // El registro (FR-072)
    // =====================================================================================

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"CURRENT_WEATHER", "DAILY_FORECAST"})
    @DisplayName("El registro dice si la petición se atendió con lo guardado, sin añadir otro dato (005, FR-072)")
    void theLogSaysWhetherTheResponseWasSaved(String operation, CapturedOutput output) throws Exception {
        String[] city = freshCity();
        String path = operation.equals("CURRENT_WEATHER") ? WEATHER : FORECAST;

        fetch(path, city);
        fetch(path, city);
        fetch(path, city);

        List<Map<String, Object>> lines = successLines(output, operation, city);
        assertThat(lines).as("(005, FR-072) una línea por petición").hasSize(3);
        assertThat(saved(lines.get(0))).as("(005, FR-072) la primera la atendió el proveedor").isFalse();
        assertThat(saved(lines.get(1))).as("(005, FR-072) la segunda, lo guardado").isTrue();
        assertThat(saved(lines.get(2))).as("(005, FR-072) la tercera, lo guardado").isTrue();
        assertThat(lines.get(1).keySet()).as("(005, FR-072) la línea de lo guardado no añade ningún otro dato")
                .containsExactlyInAnyOrderElementsOf(lines.get(0).keySet());
        assertThat(lines.get(2).keySet()).containsExactlyInAnyOrderElementsOf(lines.get(0).keySet());
        assertThat(lines.get(1)).containsEntry("outcome", "SUCCESS").containsKey("durationMs");
    }

    // =====================================================================================
    // Lo guardado no lleva nada de nadie (FR-070, FR-053)
    // =====================================================================================

    @Test
    @DisplayName("Servida de lo guardado, la respuesta no revela quién consultó antes ni cómo, y nada de eso sale en registros, métricas ni cuerpos (005, FR-070, FR-053)")
    void aSavedResponseRevealsNothingAboutWhoAskedBeforeOrHow(CapturedOutput output) throws Exception {
        List<String> bodies = new ArrayList<>();

        // Primera persona: busca, se identifica por ubicación y consulta la ciudad que le devolvieron.
        bodies.add(call(get("/api/v1/cities").param("query", SEARCH_TEXT), true));
        String located = call(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                .content(LOCATION_BODY), true);
        bodies.add(located);
        String[] city = {Double.toString(JsonPath.<Double>read(located, "$.city.latitude")),
                Double.toString(JsonPath.<Double>read(located, "$.city.longitude"))};
        String firstWeather = call(get(WEATHER).param("latitude", city[0]).param("longitude", city[1]), true);
        String firstForecast = call(get(FORECAST).param("latitude", city[0]).param("longitude", city[1]), true);

        // Un fallo, para que también las respuestas de error entren en la comprobación.
        providers.respondWith(OPEN_METEO, "/v1/forecast", SimulatedProviders.reply(500, "{\"error\":true}", null));
        bodies.add(call(get(FORECAST).param("latitude", "62.5").param("longitude", "10.25"), true));
        providers.respondWith(OPEN_METEO, "/v1/forecast", fresh());

        // Otra persona, con otras cabeceras y otra dirección, elige esa misma ciudad: se sirve de lo guardado.
        int arrivals = providers.arrivals(OPEN_METEO);
        String secondWeather = call(get(WEATHER).param("latitude", city[0]).param("longitude", city[1]), false);
        String secondForecast = call(get(FORECAST).param("latitude", city[0]).param("longitude", city[1]), false);

        assertThat(providers.arrivals(OPEN_METEO)).as("(005, FR-070) la segunda persona no llamó al proveedor")
                .isEqualTo(arrivals);
        assertThat(secondWeather).as("(005, FR-070) el clima no cambia según quién lo consulta").isEqualTo(firstWeather);
        assertThat(secondForecast).as("(005, FR-070) el pronóstico tampoco").isEqualTo(firstForecast);
        bodies.addAll(List.of(firstWeather, firstForecast, secondWeather, secondForecast));
        assertThat(output.getAll()).as("hubo respuestas servidas de lo guardado").contains("\"saved\":true");

        List<String> secrets = new ArrayList<>(List.of(SEARCH_TEXT, USERNAME, FIRST_FORWARDED_FOR, FIRST_FORWARDED,
                FIRST_REMOTE, SECOND_FORWARDED_FOR, SECOND_REMOTE, FIRST_AGENT, SECOND_AGENT, FIRST_COOKIE,
                SECOND_COOKIE));
        secrets.addAll(LOCATION_TRACES);

        // Sin la marca de tiempo de cada línea (segundos con fracción): una hora como ...:31.441Z contiene
        // "31.44" sin que haya ninguna filtración. El resto de la línea se compara entera.
        String logs = output.getAll().replaceAll("\"@timestamp\":\"[^\"]*\"", "\"@timestamp\":\"\"")
                .toLowerCase(Locale.ROOT);
        String metrics = describeAll().toLowerCase(Locale.ROOT);
        for (String secret : secrets) {
            String lower = secret.toLowerCase(Locale.ROOT);
            assertThat(logs).as("(005, FR-053) registros sin '%s'", secret).doesNotContain(lower);
            assertThat(metrics).as("(005, FR-053) métricas sin '%s'", secret).doesNotContain(lower);
            for (String body : bodies) {
                assertThat(body.toLowerCase(Locale.ROOT)).as("(005, FR-053) cuerpo sin '%s'", secret)
                        .doesNotContain(lower);
            }
        }
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    /** Hace la petición como la primera o la segunda persona: cada una, con sus cabeceras y su dirección. */
    private String call(MockHttpServletRequestBuilder request, boolean first) throws Exception {
        MvcResult result = mvc.perform(request
                        .header("X-Forwarded-For", first ? FIRST_FORWARDED_FOR : SECOND_FORWARDED_FOR)
                        .header("Forwarded", "for=" + (first ? FIRST_FORWARDED : SECOND_FORWARDED_FOR))
                        .header("User-Agent", first ? FIRST_AGENT : SECOND_AGENT)
                        .header("Cookie", first ? FIRST_COOKIE : SECOND_COOKIE)
                        .with(servletRequest -> {
                            servletRequest.setRemoteAddr(first ? FIRST_REMOTE : SECOND_REMOTE);
                            return servletRequest;
                        }))
                .andReturn();
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private double count(String data, String source) {
        Counter counter = registry.find(METRIC).tag("data", data).tag("source", source).counter();
        assertThat(counter).as("(005, FR-073) falta %s data=%s source=%s", METRIC, data, source).isNotNull();
        return counter.count();
    }

    private double total() {
        return count("current_weather", "provider") + count("current_weather", "saved")
                + count("daily_forecast", "provider") + count("daily_forecast", "saved");
    }

    /** Las líneas de éxito de {@code operation} para la ciudad dada, en el orden en que se escribieron. */
    private static List<Map<String, Object>> successLines(CapturedOutput output, String operation, String[] city) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String line : output.getAll().lines().toList()) {
            if (!line.startsWith("{") || !line.contains("\"operation\":\"" + operation + "\"")) {
                continue;
            }
            Map<String, Object> entry = JsonPath.read(line, "$");
            if ("SUCCESS".equals(entry.get("outcome"))
                    && Double.parseDouble(city[0]) == ((Number) entry.get("latitude")).doubleValue()) {
                result.add(entry);
            }
        }
        return result;
    }

    private static boolean saved(Map<String, Object> line) {
        Object value = line.get("saved");
        assertThat(value).as("(005, FR-072) la línea lleva `saved`: %s", line).isNotNull();
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private String describeAll() {
        StringBuilder text = new StringBuilder();
        for (Meter meter : registry.getMeters()) {
            text.append(meter.getId().getName());
            for (Tag tag : meter.getId().getTags()) {
                text.append(' ').append(tag.getKey()).append('=').append(tag.getValue());
            }
            text.append('\n');
        }
        return text.toString();
    }
}
