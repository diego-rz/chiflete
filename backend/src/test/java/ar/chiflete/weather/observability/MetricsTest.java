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
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;

/**
 * Métricas por endpoint para comprobar volumen, latencia y tasa de error (FR-028c, SC-002,
 * SC-003), sin el texto buscado ni IPs en ninguna etiqueta (FR-028b). En 002, también para
 * nearest-city, sin la ubicación del usuario ni la credencial de GeoNames (FR-022, FR-020). En 004,
 * también para el pronóstico diario, sin coordenadas en las etiquetas (FR-035).
 */
@SpringBootTest
@AutoConfigureMockMvc
class MetricsTest {

    private static final String SEARCH_TEXT = "cordoba";
    private static final String USER_IP = "203.0.113.7";
    private static final String GEONAMES_USERNAME = "usuario-metricas-zz";

    private static HttpServer provider;

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry registry;

    @BeforeAll
    static void startProvider() throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serve("/v1/search", "/openmeteo/search-cordoba.json");
        // La misma ruta sirve el clima actual y, si la consulta pide `daily`, el pronóstico (004).
        byte[] current = fixture("/openmeteo/forecast-cordoba.json");
        byte[] daily = fixture("/openmeteo/daily-cordoba.json");
        provider.createContext("/v1/forecast", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            respond(exchange, query != null && query.contains("daily=") ? daily : current);
        });
        serve("/v1/get", "/openmeteo/get-cordoba.json");
        serve("/findNearbyPlaceNameJSON", "/geonames/nearby-cordoba.json");
        provider.start();
    }

    @AfterAll
    static void stopProvider() {
        provider.stop(0);
    }

    @DynamicPropertySource
    static void providerUrls(DynamicPropertyRegistry properties) {
        String url = "http://127.0.0.1:" + provider.getAddress().getPort();
        properties.add("chiflete.open-meteo.geocoding-url", () -> url);
        properties.add("chiflete.open-meteo.forecast-url", () -> url);
        properties.add("chiflete.geonames.url", () -> url);
        properties.add("chiflete.geonames.username", () -> GEONAMES_USERNAME);
    }

    @Test
    void nearestCityHasItsOwnTimerAndNoLocationOrCredentialInTags() throws Exception {
        mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-31.43777,\"longitude\":-64.21999}"))
                .andExpect(status().isOk());

        Timer nearest = registry.find("http.server.requests").tag("uri", "/api/v1/nearest-city").tag("status", "200")
                .timer();
        assertThat(nearest).isNotNull();
        assertThat(nearest.count()).isGreaterThanOrEqualTo(1);
        assertThat(nearest.totalTime(TimeUnit.NANOSECONDS)).isPositive();

        List<String> clientUris = registry.find("http.client.requests").meters().stream()
                .map(m -> m.getId().getTag("uri")).toList();
        assertThat(clientUris)
                .contains("/findNearbyPlaceNameJSON?lat={lat}&lng={lng}&maxRows=1&cities=cities1000&radius=300&username={username}")
                .contains("/v1/get?id={id}&language=es&format=json");

        assertThat(registry.getMeters().stream().flatMap(m -> m.getId().getTags().stream()).map(Tag::getValue))
                .noneMatch(v -> v.contains(GEONAMES_USERNAME) || v.contains("31.4") || v.contains("64.2"));
    }

    @Test
    void eachEndpointHasItsOwnTimerWithStatusAndLatency() throws Exception {
        mvc.perform(get("/api/v1/cities").param("query", SEARCH_TEXT).header("X-Forwarded-For", USER_IP))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/current-weather").param("latitude", "-31.4135").param("longitude", "-64.18105")
                .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/cities").param("query", "co"))
                .andExpect(status().isBadRequest());

        Timer search = registry.find("http.server.requests").tag("uri", "/api/v1/cities").tag("status", "200").timer();
        Timer weather = registry.find("http.server.requests").tag("uri", "/api/v1/current-weather").tag("status", "200")
                .timer();
        Timer invalid = registry.find("http.server.requests").tag("uri", "/api/v1/cities").tag("status", "400").timer();
        assertThat(search).isNotNull();
        assertThat(weather).isNotNull();
        assertThat(invalid).isNotNull();
        assertThat(search.count()).isGreaterThanOrEqualTo(1);
        assertThat(search.totalTime(TimeUnit.NANOSECONDS)).isPositive();
        assertThat(weather.count()).isGreaterThanOrEqualTo(1);
        assertThat(weather.totalTime(TimeUnit.NANOSECONDS)).isPositive();

        Collection<Meter> client = registry.find("http.client.requests").meters();
        assertThat(client).isNotEmpty();

        Collection<Meter> all = registry.getMeters();
        assertThat(all.stream().flatMap(m -> m.getId().getTags().stream()).map(Tag::getValue))
                .noneMatch(v -> v.toLowerCase().contains(SEARCH_TEXT) || v.contains(USER_IP));
    }

    @Test
    void dailyForecastHasItsOwnTimerAndNoCoordinatesInTags() throws Exception {
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135").param("longitude", "-64.18105")
                .header("X-Forwarded-For", USER_IP))
                .andExpect(status().isOk());

        Timer daily = registry.find("http.server.requests").tag("uri", "/api/v1/daily-forecast")
                .tag("status", "200").timer();
        assertThat(daily).isNotNull();
        assertThat(daily.count()).isGreaterThanOrEqualTo(1);
        assertThat(daily.totalTime(TimeUnit.NANOSECONDS)).isPositive();

        List<String> clientUris = registry.find("http.client.requests").meters().stream()
                .map(m -> m.getId().getTag("uri")).toList();
        assertThat(clientUris).contains("/v1/forecast?latitude={latitude}&longitude={longitude}"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
                + "wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset"
                + "&timezone=auto&forecast_days=7");

        assertThat(registry.getMeters().stream().flatMap(m -> m.getId().getTags().stream()).map(Tag::getValue))
                .noneMatch(v -> v.contains("31.4") || v.contains("64.1") || v.contains(USER_IP));
    }

    private static void serve(String path, String fixture) throws IOException {
        byte[] body = fixture(fixture);
        provider.createContext(path, exchange -> respond(exchange, body));
    }

    private static byte[] fixture(String path) throws IOException {
        try (InputStream in = MetricsTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }

    private static void respond(HttpExchange exchange, byte[] body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
