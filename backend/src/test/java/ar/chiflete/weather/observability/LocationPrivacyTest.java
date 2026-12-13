package ar.chiflete.weather.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;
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
// 005 (US8): la prueba nueva va después, para que lo que imprime MockMvc si falla no entre en la salida que mide la otra.
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LocationPrivacyTest {

    /** Ubicación reconocible y lejos de las coordenadas de la ciudad devuelta. */
    private static final String BODY = "{\"latitude\":-31.43777,\"longitude\":-64.21999}";
    private static final List<String> LOCATION_TRACES = List.of("31.43777", "64.21999", "31.44", "64.22");
    private static final String USERNAME = "usuario-secreto-zz";

    private static final AtomicInteger weatherCalls = new AtomicInteger();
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
        // 005 (US8): el clima de la ciudad que devuelve la identificación, con una llamada contada.
        byte[] weather = fixture("/openmeteo/forecast-cordoba.json");
        provider.createContext("/v1/forecast", exchange -> {
            weatherCalls.incrementAndGet();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, weather.length);
            exchange.getResponseBody().write(weather);
            exchange.close();
        });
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
    @Order(1)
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

    /**
     * Identificarse por ubicación y consultar después el clima de la ciudad devuelta, dos veces (005, US8):
     * la segunda se sirve de lo guardado y, como la primera, no deja la ubicación del usuario ni la
     * credencial en registros ni métricas. Lo guardado lleva las coordenadas de la ciudad, nunca las del
     * usuario (FR-053, FR-062, FR-070).
     */
    @Test
    @Order(2)
    void aSecondWeatherQueryServedFromSavedResponsesDoesNotLeakTheLocation(CapturedOutput output) throws Exception {
        String located = mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // Una segunda identificación llama otra vez: la ubicación no se guarda (FR-062).
        mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
        double latitude = com.jayway.jsonpath.JsonPath.read(located, "$.city.latitude");
        double longitude = com.jayway.jsonpath.JsonPath.read(located, "$.city.longitude");
        int before = weatherCalls.get();

        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/current-weather").param("latitude", Double.toString(latitude))
                    .param("longitude", Double.toString(longitude))).andExpect(status().isOk());
        }

        assertThat(weatherCalls.get() - before).as("(005, FR-013, FR-053) la segunda consulta no llamó al proveedor")
                .isEqualTo(1);
        // Sin la marca de tiempo de cada línea: una hora como ...:31.441Z contiene "31.44" sin filtración alguna.
        String logs = output.getAll().replaceAll("\"@timestamp\":\"[^\"]*\"", "\"@timestamp\":\"\"");
        assertThat(logs).as("(005, FR-072) la segunda consulta se registró como servida de lo guardado")
                .contains("\"saved\":true");
        assertThat(logs).doesNotContain(USERNAME);
        LOCATION_TRACES.forEach(trace -> assertThat(logs).as("(005, FR-053) registros sin %s", trace)
                .doesNotContain(trace));

        List<String> tags = new java.util.ArrayList<>(tagValues(registry.find("http.server.requests").meters()));
        tags.addAll(tagValues(registry.find("http.client.requests").meters()));
        tags.addAll(tagValues(registry.find("chiflete.responses").meters()));
        assertThat(tags).as("(005, FR-053) métricas sin la ubicación ni la credencial")
                .noneMatch(v -> v.contains(USERNAME) || LOCATION_TRACES.stream().anyMatch(v::contains));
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
