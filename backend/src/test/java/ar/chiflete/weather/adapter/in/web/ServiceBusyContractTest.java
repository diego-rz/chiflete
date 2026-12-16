package ar.chiflete.weather.adapter.in.web;

import static ar.chiflete.weather.usage.UsageTestSupport.request;
import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.yaml.snakeyaml.Yaml;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.support.SimulatedProviders.Target;
import ar.chiflete.weather.usage.UsageTestSupport.Op;

/**
 * Las cuatro operaciones saturadas responden {@code 503} con {@code {"code":"SERVICE_BUSY"}}, válido
 * según {@code contract/openapi.yaml}, tanto por tope alcanzado como por cupo agotado (005, US1).
 *
 * <p>Recorre la aplicación completa con proveedores simulados y un reloj de pruebas; los topes se
 * reducen por configuración a una llamada por minuto en Open-Meteo y una identificación por hora en
 * GeoNames.
 */
@SpringBootTest(properties = {
        "chiflete.limits.open-meteo.per-minute=1",
        "chiflete.limits.geonames.per-hour=3"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
class ServiceBusyContractTest {

    private static final String CONTRACT = CitiesContractTest.CONTRACT;
    private static final String SERVICE_BUSY = "{\"code\":\"SERVICE_BUSY\"}";

    private static SimulatedProviders providers;

    @Autowired
    MockMvc mvc;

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
        providers.reset();
    }

    private ResultActions perform(Op op) throws Exception {
        return mvc.perform(request(op));
    }

    private ResultActions expectBusy(Op op) throws Exception {
        return perform(op)
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(CONTRACT))
                .andExpect(content().json(SERVICE_BUSY, true));
    }

    // ---- Por tope alcanzado (FR-009) ----

    @ParameterizedTest(name = "{0}")
    @EnumSource(Op.class)
    @DisplayName("Tope alcanzado: 503 SERVICE_BUSY válido según el contrato (005, FR-009)")
    void limitReachedRespondsServiceBusy(Op op) throws Exception {
        perform(op).andExpect(status().isOk());

        expectBusy(op);
        // El rechazo no llama al proveedor: solo las dos llamadas de la primera petición.
        assertThat(providers.arrivals(Target.OPEN_METEO) + providers.arrivals(Target.GEONAMES))
                .isEqualTo(op == Op.LOCATION ? 2 : 1);
    }

    // ---- Por cupo agotado (FR-009) ----

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Op.class, names = {"SEARCH", "CURRENT", "FORECAST"})
    @DisplayName("Open-Meteo informa cupo agotado: 503 SERVICE_BUSY, en el aviso y durante la pausa (005, FR-009)")
    void openMeteoQuotaExhaustedRespondsServiceBusy(Op op) throws Exception {
        // Cupo por hora agotado: pausa de 15 min, que sigue cuando el minuto del tope ya pasó.
        providers.respondWith(Target.OPEN_METEO,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-hourly.json", "3600"));

        expectBusy(op);
        providers.respondWith(Target.OPEN_METEO, SimulatedProviders.ok());
        clock.advance(Duration.ofMinutes(5));
        expectBusy(op);
        assertThat(providers.arrivals(Target.OPEN_METEO)).as("la pausa no llama al proveedor").isEqualTo(1);
    }

    @Test
    @DisplayName("GeoNames informa cupo agotado: 503 SERVICE_BUSY, en el aviso y durante la pausa (005, FR-009)")
    void geoNamesQuotaExhaustedRespondsServiceBusy() throws Exception {
        providers.respondWith(Target.GEONAMES,
                SimulatedProviders.fixture(200, "/geonames/error-hourly-limit.json", null));

        expectBusy(Op.LOCATION);
        providers.respondWith(Target.GEONAMES, SimulatedProviders.ok());
        clock.advance(Duration.ofMinutes(5));
        expectBusy(Op.LOCATION);
        assertThat(providers.arrivals(Target.GEONAMES)).as("la pausa no llama al proveedor").isEqualTo(1);
    }

    @Test
    @DisplayName("Open-Meteo informa cupo agotado al completar una ubicación: 503 SERVICE_BUSY (005, FR-009)")
    void openMeteoQuotaExhaustedWhileCompletingALocationRespondsServiceBusy() throws Exception {
        providers.respondWith(Target.OPEN_METEO, SimulatedProviders.OPEN_METEO_GET,
                SimulatedProviders.fixture(429, "/openmeteo/error-429-minutely.json", "60"));

        expectBusy(Op.LOCATION);
        assertThat(providers.arrivals(Target.GEONAMES)).isEqualTo(1);
        assertThat(providers.arrivals(Target.OPEN_METEO)).isEqualTo(1);
    }

    // ---- El contrato declara la respuesta en las cuatro operaciones (FR-010) ----

    @Test
    @DisplayName("El contrato declara la respuesta 503 SERVICE_BUSY en las cuatro operaciones (005, FR-010)")
    @SuppressWarnings("unchecked")
    void contractDeclaresServiceBusyInEveryOperation() throws IOException {
        Map<String, Object> contract = new Yaml().load(Files.readString(Path.of(CONTRACT)));
        Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) contract.get("paths");
        Map<String, Object> components = (Map<String, Object>) contract.get("components");
        Map<String, Object> responses = (Map<String, Object>) components.get("responses");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");

        for (String path : List.of("/api/v1/cities", "/api/v1/nearest-city", "/api/v1/current-weather",
                "/api/v1/daily-forecast")) {
            Map<String, Object> operation = (Map<String, Object>) paths.get(path).values().iterator().next();
            Map<String, Object> declared = (Map<String, Object>) operation.get("responses");
            assertThat(declared).as("(005, FR-010) respuestas de %s", path).containsKey("503");
            assertThat(((Map<String, Object>) declared.get("503")).get("$ref")).as("(005, FR-010) 503 de %s", path)
                    .isEqualTo("#/components/responses/ServiceBusy");
        }
        assertThat(responses).containsKey("ServiceBusy");
        Map<String, Object> error = (Map<String, Object>) schemas.get("Error");
        Map<String, Object> code = (Map<String, Object>) ((Map<String, Object>) error.get("properties")).get("code");
        assertThat((List<String>) code.get("enum")).as("(005, FR-010) códigos de error").contains("SERVICE_BUSY");
    }
}
