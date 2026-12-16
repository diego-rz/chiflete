package ar.chiflete.weather.usage;

import static ar.chiflete.weather.support.SimulatedProviders.Target.GEONAMES;
import static ar.chiflete.weather.support.SimulatedProviders.Target.OPEN_METEO;
import static ar.chiflete.weather.usage.UsageTestSupport.assertBusy;
import static ar.chiflete.weather.usage.UsageTestSupport.assertStatus;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import ar.chiflete.weather.support.MutableClock;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.SimulatedProviders;
import ar.chiflete.weather.usage.UsageTestSupport.Op;

/**
 * Sin {@code GEONAMES_USERNAME}, la ubicación responde siempre 502 y no consume cupo de ningún
 * proveedor, tampoco tras más peticiones que el tope (005, US1). Necesita su propio contexto: la
 * credencial se lee al arrancar.
 */
@SpringBootTest(properties = {
        "chiflete.limits.open-meteo.per-minute=5",
        "chiflete.limits.geonames.per-hour=12"})
@AutoConfigureMockMvc
@Import(MutableClockConfiguration.class)
class NearestCityWithoutCredentialTest {

    private static final int PER_MINUTE = 5;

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
        // Credencial vacía: la aplicación arranca y la ubicación no puede atenderse.
        providers.register(properties, "");
    }

    @BeforeEach
    void isolateFromOtherTests() {
        clock.advance(Duration.ofHours(25));
        providers.useClock(clock);
        providers.reset();
        api = new UsageTestSupport(mvc);
    }

    @Test
    @DisplayName("Sin credencial, la ubicación responde siempre 502 aunque se supere el tope, sin llamar ni consumir (005, FR-001, FR-002, FR-007)")
    void withoutCredentialLocationAlwaysFailsAndConsumesNothing() {
        // Más peticiones que cualquier tope: si consumieran, pasarían a responder 503.
        for (int i = 0; i < 10 * PER_MINUTE; i++) {
            assertStatus(api.send(Op.LOCATION), 502, "PROVIDER_UNAVAILABLE");
        }

        assertThat(providers.arrivals(GEONAMES)).as("(005, FR-002) GeoNames no recibe llamadas").isZero();
        assertThat(providers.arrivals(OPEN_METEO)).as("(005, FR-001) Open-Meteo no recibe llamadas").isZero();
        // Ningún consumo de Open-Meteo se reservó en vano: el tope sigue entero.
        assertThat(api.attemptDirect(PER_MINUTE + 1)).isEqualTo(PER_MINUTE);
        assertBusy(api.send(Op.SEARCH));
    }
}
