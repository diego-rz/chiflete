package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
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
class ForecastPrivacyTest {

    /** Las mismas trazas de ubicación de usuario que LocationPrivacyTest. */
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String USER_IP = "198.51.100.23";

    private static final AtomicBoolean providerDown = new AtomicBoolean();
    private static HttpServer provider;

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry registry;

    @BeforeAll
    static void startProvider() throws IOException {
        byte[] daily;
        try (InputStream in = ForecastPrivacyTest.class.getResourceAsStream("/openmeteo/daily-cordoba.json")) {
            daily = in.readAllBytes();
        }
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/v1/forecast", exchange -> {
            if (providerDown.get()) {
                exchange.sendResponseHeaders(500, -1);
            } else {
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
    void neitherUserLocationNorIpReachLogsMetricsOrErrors(CapturedOutput output) throws Exception {
        providerDown.set(false);
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135").param("longitude", "-64.18105")
                        .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isOk());

        providerDown.set(true);
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135").param("longitude", "-64.18105")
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
}
