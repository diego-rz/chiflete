package ar.chiflete.weather.adapter.in.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.adapter.out.openmeteo.OpenMeteoDailyForecastProvider;
import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.application.service.Gates;
import ar.chiflete.weather.application.service.Gates.RecordingMetrics;
import ar.chiflete.weather.application.service.GetDailyForecastService;
import ar.chiflete.weather.application.service.RecentResponses;

/**
 * El endpoint del pronóstico diario cumple contract/openapi.yaml (004, Principio II). Usa el caso
 * de uso y el adaptador reales sobre las respuestas capturadas de Open-Meteo, así que también se
 * ejercitan las reglas del dominio (UV, 00:00, ausentes) y la regla "sin días = 502".
 */
@WebMvcTest(CitiesController.class)
@Import(DailyForecastContractTest.Wiring.class)
class DailyForecastContractTest {

    @TestConfiguration
    static class Wiring {
        private final RestClient.Builder builder = RestClient.builder().baseUrl("https://forecast.test");
        private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        @Bean
        MockRestServiceServer openMeteo() {
            return server;
        }

        @Bean
        GetDailyForecast getDailyForecast() {
            return new GetDailyForecastService(new OpenMeteoDailyForecastProvider(builder.build()), Clock.systemUTC(),
                    Gates.unlimited(Clock.systemUTC()), new RecordingMetrics(),
                    new RecentResponses<>(Clock.systemUTC()));
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    MockRestServiceServer openMeteo;

    @MockitoBean
    SearchCities searchCities;

    @MockitoBean
    GetCurrentWeather getCurrentWeather;

    @MockitoBean
    FindNearestCity findNearestCity;

    @BeforeEach
    void resetProvider() {
        openMeteo.reset();
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = DailyForecastContractTest.class.getResourceAsStream("/openmeteo/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void providerAnswers(String fixture) throws IOException {
        openMeteo.expect(anything()).andRespond(withSuccess(fixture(fixture), MediaType.APPLICATION_JSON));
    }

    private ResultActions getCordoba() throws Exception {
        return mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135").param("longitude", "-64.18105"));
    }

    @Test
    void completeForecastIsValid() throws Exception {
        providerAnswers("daily-cordoba.json");

        getCordoba()
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(jsonPath("$.measurementSystem").value("METRIC"))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[6].date").value("2026-12-10"))
                .andExpect(content().json("""
                        {"measurementSystem":"METRIC","days":[
                         {"date":"2026-12-04","condition":"CLOUDY","temperatureMax":24.3,"temperatureMin":14.8,
                          "precipitationProbability":0,"windSpeedMax":16.6,"windDirection":30,"uvIndex":9,
                          "sunrise":"06:04","sunset":"20:09"},
                         {"date":"2026-12-05"},{"date":"2026-12-06"},{"date":"2026-12-07"},
                         {"date":"2026-12-08"},{"date":"2026-12-09"},
                         {"date":"2026-12-10","condition":"CLOUDY","uvIndex":4,"sunrise":"06:05","sunset":"20:14"}]}
                        """, false));
    }

    @Test
    void missingValuesAreOmittedAndZeroIsKept() throws Exception {
        providerAnswers("daily-partial.json");

        getCordoba()
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("""
                        {"date":"2026-12-04","condition":"CLOUDY","temperatureMax":24.3,"temperatureMin":14.8,
                         "precipitationProbability":0,"windSpeedMax":0.0,"windDirection":30,
                         "sunrise":"06:04","sunset":"20:09"}
                        """.transform(day -> "{\"measurementSystem\":\"METRIC\",\"days\":[" + day
                        + ",{},{},{},{},{},{}]}"), false))
                .andExpect(jsonPath("$.days[0].uvIndex").doesNotExist())
                .andExpect(jsonPath("$.days[1].temperatureMin").doesNotExist())
                .andExpect(jsonPath("$.days[2].precipitationProbability").doesNotExist())
                .andExpect(jsonPath("$.days[3].windDirection").doesNotExist())
                .andExpect(jsonPath("$.days[4].condition").doesNotExist())
                .andExpect(jsonPath("$.days[5].sunrise").doesNotExist())
                .andExpect(jsonPath("$.days[5].sunset").value("20:13"));
    }

    @Test
    void polarNightOmitsSunriseAndSunset() throws Exception {
        providerAnswers("daily-longyearbyen-polar-night.json");

        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "78.22").param("longitude", "15.65"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[*].sunrise").isEmpty())
                .andExpect(jsonPath("$.days[*].sunset").isEmpty())
                .andExpect(jsonPath("$.days[0].uvIndex").value(0))
                .andExpect(jsonPath("$.days[0].condition").value("SNOW"));
    }

    /*
     * Los dos casos 400 no aplican openApi().isValid(...): el validador comprueba también la
     * petición, y estas la incumplen a propósito (latitude > 90, longitude ausente), así que falla
     * con validation.request.parameter.* antes de mirar la respuesta. Se comprueba el cuerpo exacto
     * {"code":"INVALID_REQUEST"}, igual que en CurrentWeatherContractTest.
     */
    @Test
    void outOfRangeLatitudeReturnsInvalidRequest() throws Exception {
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "91").param("longitude", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
        openMeteo.verify();
    }

    @Test
    void missingLongitudeReturnsInvalidRequest() throws Exception {
        mvc.perform(get("/api/v1/daily-forecast").param("latitude", "-31.4135"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void providerDownReturns502() throws Exception {
        openMeteo.expect(anything()).andRespond(withServerError());

        getCordoba()
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"PROVIDER_UNAVAILABLE\"}", true));
    }

    @Test
    void noDaysReturns502() throws Exception {
        providerAnswers("daily-empty.json");

        getCordoba()
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"PROVIDER_UNAVAILABLE\"}", true));
    }

    @Test
    void providerTimeoutReturns504() throws Exception {
        openMeteo.expect(anything()).andRespond(withException(new SocketTimeoutException("Read timed out")));

        getCordoba()
                .andExpect(status().isGatewayTimeout())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"PROVIDER_TIMEOUT\"}", true));
    }
}
