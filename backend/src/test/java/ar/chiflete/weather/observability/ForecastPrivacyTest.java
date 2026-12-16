package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpServer;

import ar.chiflete.weather.support.ProviderBodies;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;

/**
 * El pronóstico diario se pide con las coordenadas de la ciudad, y ni la ubicación del usuario ni
 * su IP aparecen en logs, métricas ni respuestas de error (004, FR-032, SC-011, Principios IV y
 * V). Open-Meteo se simula con el HttpServer del JDK, así que se ejercita el cliente HTTP real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
// 005 (US8): la prueba nueva va después, para que lo que imprime MockMvc si falla no entre en la salida que mide la otra.
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ForecastPrivacyTest {

    /** Las mismas trazas de ubicación de usuario que LocationPrivacyTest. */
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String USER_IP = "198.51.100.23";

    private static final AtomicBoolean providerDown = new AtomicBoolean();
    private static final AtomicInteger providerCalls = new AtomicInteger();
    private static HttpServer provider;

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry registry;

    @BeforeAll
    static void startProvider() throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/v1/forecast", exchange -> {
            providerCalls.incrementAndGet();
            if (providerDown.get()) {
                exchange.sendResponseHeaders(500, -1);
            } else {
                // 005 (US8): el primer día es hoy en la zona de la ciudad, para que se pueda guardar (FR-066).
                byte[] daily = ProviderBodies.forecast(ZoneId.of("America/Argentina/Cordoba"), Instant.now())
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, daily.length);
                exchange.getResponseBody().write(daily);
            }
            exchange.close();
        });
        provider.start();
    }

    @AfterAll
    static void stopProvider() {
        provider.stop(0);
    }

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry properties) {
        String url = "http://127.0.0.1:" + provider.getAddress().getPort();
        properties.add("chiflete.open-meteo.geocoding-url", () -> url);
        properties.add("chiflete.open-meteo.forecast-url", () -> url);
        properties.add("chiflete.geonames.url", () -> url);
        properties.add("chiflete.geonames.username", () -> "usuario-pronostico-zz");
    }

    @Test
    @Order(1)
    void neitherUserLocationNorIpReachLogsMetricsOrErrors(CapturedOutput output) throws Exception {
        providerDown.set(false);
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135").param("longitude", "-64.18105")
                        .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isOk());

        providerDown.set(true);
        // 005 (US8): otra ciudad, porque la primera ya está guardada y se serviría sin llamar al proveedor.
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-32.9468").param("longitude", "-60.6393")
                        .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isBadGateway())
                .andExpect(content().json("{\"code\":\"PROVIDER_UNAVAILABLE\"}", true));
        providerDown.set(false);

        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "91").param("longitude", "-64.18105")
                        .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));

        assertThat(output.getAll()).contains("\"operation\":\"DAILY_FORECAST\"").doesNotContain(USER_IP);
        LOCATION_TRACES.forEach(trace -> assertThat(output.getAll()).doesNotContain(trace));

        List<String> tags = registry.getMeters().stream().flatMap(m -> m.getId().getTags().stream())
                .map(Tag::getValue).toList();
        assertThat(tags).contains("/api/v1/daily-forecast");
        assertThat(tags).noneMatch(v -> v.contains(USER_IP) || LOCATION_TRACES.stream().anyMatch(v::contains)
                || v.contains("31.4") || v.contains("64.1"));
    }

    /**
     * Una segunda consulta servida de lo guardado (005, US8) no deja la IP ni la ubicación del usuario en
     * registros ni métricas: lo guardado se clava a la ciudad, no a quien la consultó (FR-053, FR-070).
     */
    @Test
    @Order(2)
    void aSecondQueryServedFromSavedResponsesLeaksNeitherLocationNorIp(CapturedOutput output) throws Exception {
        providerDown.set(false);
        int before = providerCalls.get();

        for (String ip : List.of(USER_IP, "198.51.100.99")) {
            mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-34.6037").param("longitude", "-58.3816")
                            .header("X-Forwarded-For", ip))
                    .andExpect(status().isOk());
        }

        assertThat(providerCalls.get() - before).as("(005, FR-013, FR-053) la segunda consulta no llamó al proveedor")
                .isEqualTo(1);
        // Sin la marca de tiempo de cada línea: una hora como ...:31.441Z contiene "31.44" sin filtración alguna.
        String logs = output.getAll().replaceAll("\"@timestamp\":\"[^\"]*\"", "\"@timestamp\":\"\"");
        assertThat(logs).as("(005, FR-072) la segunda consulta se registró como servida de lo guardado")
                .contains("\"saved\":true");
        assertThat(logs).doesNotContain(USER_IP).doesNotContain("198.51.100.99");
        LOCATION_TRACES.forEach(trace -> assertThat(logs).as("(005, FR-053) registros sin %s", trace)
                .doesNotContain(trace));

        List<String> tags = registry.getMeters().stream().flatMap(m -> m.getId().getTags().stream())
                .map(Tag::getValue).toList();
        assertThat(tags).noneMatch(v -> v.contains(USER_IP) || v.contains("198.51.100.99")
                || LOCATION_TRACES.stream().anyMatch(v::contains) || v.contains("34.6037") || v.contains("58.3816"));
    }
}
