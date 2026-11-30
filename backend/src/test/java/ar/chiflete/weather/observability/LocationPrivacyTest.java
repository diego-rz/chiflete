package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpServer;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;

/**
 * Ni la ubicación del usuario (con ninguna precisión) ni la credencial de GeoNames aparecen en
 * logs ni métricas (FR-020, SC-005, Principios IV y V). GeoNames y Open-Meteo se simulan con el
 * HttpServer del JDK, así que se ejercitan los clientes HTTP reales.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LocationPrivacyTest {

    /** Ubicación reconocible y lejos de las coordenadas de la ciudad devuelta. */
    private static final String BODY = "{\"latitude\":-31.43777,\"longitude\":-64.21999}";
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String USERNAME = "usuario-secreto-zz";

    private static HttpServer provider;

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry registry;

    @BeforeAll
    static void startProviders() throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serve("/findNearbyPlaceNameJSON", fixture("/geonames/nearby-cordoba.json"));
        serve("/v1/get", fixture("/openmeteo/get-cordoba.json"));
        provider.start();
    }

    private static void serve(String path, byte[] body) {
        provider.createContext(path, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    @AfterAll
    static void stopProviders() {
        provider.stop(0);
    }

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry properties) {
        String url = "http://127.0.0.1:" + provider.getAddress().getPort();
        properties.add("chiflete.open-meteo.geocoding-url", () -> url);
        properties.add("chiflete.open-meteo.forecast-url", () -> url);
        properties.add("chiflete.geonames.url", () -> url);
        properties.add("chiflete.geonames.username", () -> USERNAME);
    }

    @Test
    void locationAndCredentialNeverReachLogsOrMetrics(CapturedOutput output) throws Exception {
        mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        assertThat(output.getAll()).contains("\"operation\":\"NEAREST_CITY\"").doesNotContain(USERNAME);
        LOCATION_TRACES.forEach(trace -> assertThat(output.getAll()).doesNotContain(trace));

        Collection<Meter> server = registry.find("http.server.requests").meters();
        Collection<Meter> client = registry.find("http.client.requests").meters();
        assertThat(tagValues(server)).contains("/api/v1/nearest-city");
        assertThat(tagValues(client)).anyMatch(v -> v.startsWith("/findNearbyPlaceNameJSON?lat={lat}"))
                .anyMatch(v -> v.startsWith("/v1/get?id={id}"));
        List<String> tags = new java.util.ArrayList<>(tagValues(server));
        tags.addAll(tagValues(client));
        assertThat(tags).noneMatch(v -> v.contains(USERNAME)
                || LOCATION_TRACES.stream().anyMatch(v::contains));
    }

    private static List<String> tagValues(Collection<Meter> meters) {
        return meters.stream().flatMap(m -> m.getId().getTags().stream()).map(Tag::getValue).toList();
    }

    private static byte[] fixture(String path) throws IOException {
        try (InputStream in = LocationPrivacyTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }
}
