package ar.chiflete.weather.adapter.in.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.City;
import ar.chiflete.weather.domain.NearestCity;

/** El endpoint de ciudad más cercana cumple contract/openapi.yaml (Principio II, 002). */
@WebMvcTest(CitiesController.class)
class NearestCityContractTest {

    static final City CORDOBA = new City(3860259, "Córdoba", "Provincia de Córdoba", "Argentina", -31.40648, -64.18853);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SearchCities searchCities;

    @MockitoBean
    GetCurrentWeather getCurrentWeather;

    @MockitoBean
    FindNearestCity findNearestCity;

    @MockitoBean
    GetDailyForecast getDailyForecast;

    ResultActions postLocation(String body) throws Exception {
        return mvc.perform(post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void nearestCityIsValid() throws Exception {
        given(findNearestCity.find(-31.42, -64.18)).willReturn(Optional.of(new NearestCity(CORDOBA, 1.7)));

        postLocation("{\"latitude\":-31.42,\"longitude\":-64.18}")
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("""
                        {"city":{"id":3860259,"name":"Córdoba","province":"Provincia de Córdoba","country":"Argentina",
                                 "latitude":-31.40648,"longitude":-64.18853},
                         "distance":1.7}
                        """, true));
    }

    @Test
    void outOfRangeLatitudeReturnsInvalidRequest() throws Exception {
        given(findNearestCity.find(anyDouble(), anyDouble())).willThrow(new IllegalArgumentException("location out of range"));

        postLocation("{\"latitude\":91,\"longitude\":0}")
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void missingFieldReturnsInvalidRequest() throws Exception {
        postLocation("{\"latitude\":-31.42}")
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void malformedJsonReturnsInvalidRequest() throws Exception {
        postLocation("{\"latitude\":-31.42,")
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void noCityReturns404NoCityFound() throws Exception {
        given(findNearestCity.find(anyDouble(), anyDouble())).willReturn(Optional.empty());

        postLocation("{\"latitude\":-45,\"longitude\":-50}")
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"NO_CITY_FOUND\"}", true));
    }

    @Test
    void providerDownReturns502() throws Exception {
        given(findNearestCity.find(anyDouble(), anyDouble())).willThrow(new ProviderUnavailableException(18));

        postLocation("{\"latitude\":-31.42,\"longitude\":-64.18}")
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"PROVIDER_UNAVAILABLE\"}", true));
    }

    @Test
    void providerTimeoutReturns504() throws Exception {
        given(findNearestCity.find(anyDouble(), anyDouble())).willThrow(new ProviderTimeoutException());

        postLocation("{\"latitude\":-31.42,\"longitude\":-64.18}")
                .andExpect(status().isGatewayTimeout())
                .andExpect(openApi().isValid(CitiesContractTest.CONTRACT))
                .andExpect(content().json("{\"code\":\"PROVIDER_TIMEOUT\"}", true));
    }
}
