package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.in.SearchCities;
import jakarta.servlet.RequestDispatcher;

/**
 * La página de error del contenedor es la de la aplicación (005, FR-027, FR-028): el contenedor redirige a
 * {@code /error} los errores que no pasan por Spring MVC, y ahí responde el cuerpo del contrato en lugar de
 * la página de error por omisión. Sin filtros: el de entrada, con razón, no publica {@code /error}.
 */
@WebMvcTest(ApiErrorController.class)
@AutoConfigureMockMvc(addFilters = false)
class ApiErrorPageTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ApplicationContext context;

    @MockitoBean
    SearchCities searchCities;
    @MockitoBean
    GetCurrentWeather getCurrentWeather;
    @MockitoBean
    FindNearestCity findNearestCity;
    @MockitoBean
    GetDailyForecast getDailyForecast;

    @Test
    void theApplicationControllerReplacesTheDefaultOne() {
        assertThat(context.getBeansOfType(ErrorController.class).values())
                .singleElement().isInstanceOf(ApiErrorController.class);
    }

    @Test
    void aClientErrorRedirectedByTheContainerCarriesTheContractBody() throws Exception {
        mvc.perform(get("/error")
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 400)
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, "Zqxwvtext")
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/Zqxwvpath")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void anInternalErrorRedirectedByTheContainerCarriesNoBody() throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(""));
    }
}
