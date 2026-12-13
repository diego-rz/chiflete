package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;

/**
 * Traducción de errores a respuestas sin detalles internos (FR-023, Principio IV). Usa un
 * controlador que solo existe en esta prueba, para no depender de los controladores reales.
 */
@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new TestOnlyController())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void missingParameterReturnsInvalidRequest() throws Exception {
        mvc.perform(get("/test/number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void malformedParameterReturnsInvalidRequest() throws Exception {
        mvc.perform(get("/test/number").param("value", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void invalidArgumentFromDomainReturnsInvalidRequest() throws Exception {
        mvc.perform(get("/test/number").param("value", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));
    }

    @Test
    void unexpectedExceptionReturns500WithoutDetails() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(""));
    }

    @Test
    void malformedJsonBodyReturnsInvalidRequestWithoutLoggingIt(CapturedOutput output) throws Exception {
        // El cuerpo puede llevar la ubicación del usuario: ni se responde ni se registra (002, R11).
        mvc.perform(post("/test/location")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\": -31.41666,"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));

        assertThat(output.getAll()).doesNotContain("31.41666");
    }

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({
            "OPEN_METEO, LIMIT_REACHED", "OPEN_METEO, QUOTA_EXHAUSTED",
            "GEONAMES, LIMIT_REACHED", "GEONAMES, QUOTA_EXHAUSTED"})
    void aSaturatedProviderReturns503ServiceBusyWithoutDetailsOrLogErrors(String provider, String reason,
            CapturedOutput output) throws Exception {
        mvc.perform(get("/test/busy").param("provider", provider).param("reason", reason))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"code\":\"SERVICE_BUSY\"}", true));

        assertThat(output.getAll()).doesNotContain("Unexpected error");
    }

    @Test
    void theBusyResponseDoesNotRevealWhichProviderOrWhy() throws Exception {
        String body = mvc.perform(get("/test/busy").param("provider", "GEONAMES").param("reason", "QUOTA_EXHAUSTED"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContainIgnoringCase("geonames").doesNotContainIgnoringCase("quota");
    }

    @Test
    void providerFailuresStillReturn502And504() throws Exception {
        mvc.perform(get("/test/unavailable"))
                .andExpect(status().isBadGateway())
                .andExpect(content().json("{\"code\":\"PROVIDER_UNAVAILABLE\"}", true));
        mvc.perform(get("/test/timeout"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(content().json("{\"code\":\"PROVIDER_TIMEOUT\"}", true));
    }

    @Test
    void anUnsupportedMethodReturns405WithTheContractBodyAndTheRealAllow(CapturedOutput output) throws Exception {
        mvc.perform(put("/test/number").param("value", "1").accept(MediaType.TEXT_HTML))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));

        assertThat(output.getAll()).doesNotContain("Unexpected error");
    }

    @Test
    void aFormatNotOfferedReturns406WithoutBody(CapturedOutput output) throws Exception {
        mvc.perform(get("/test/json").accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().string(""));

        assertThat(output.getAll()).doesNotContain("Unexpected error");
    }

    @Test
    void aMissingResourceReturns404WithTheContractBodyWhateverFormatIsAsked(CapturedOutput output) throws Exception {
        mvc.perform(get("/test/nope").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));

        // El aviso de ruta no encontrada del servlet se silencia en application.yaml: se comprueba con la aplicación completa.
        assertThat(output.getAll()).doesNotContain("Unexpected error");
    }

    @Test
    void aClientErrorFromTheContainerOrASubsystemIsA400WithoutDetailsAndWithoutLogErrors(CapturedOutput output)
            throws Exception {
        // Lo que lanza Actuator ante un parámetro mal formado y lo que lanza Tomcat al leerlos (005, FR-030).
        for (String path : new String[] {"/test/bad-request", "/test/bad-parameter"}) {
            String body = mvc.perform(get(path))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true))
                    .andReturn().getResponse().getContentAsString();

            assertThat(body).doesNotContain("Zqxwv");
        }

        assertThat(output.getAll()).doesNotContain("Unexpected error").doesNotContain("Zqxwv")
                .doesNotContain("ERROR");
    }

    @Test
    void aStatusExceptionOfAClientErrorKeepsItsStatus(CapturedOutput output) throws Exception {
        mvc.perform(get("/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}", true));

        assertThat(output.getAll()).doesNotContain("Unexpected error");
    }

    @Test
    void aStatusExceptionOfAServerErrorIsStillLoggedAsAnErrorWithoutDetails(CapturedOutput output)
            throws Exception {
        mvc.perform(get("/test/server-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(""));

        assertThat(output.getAll()).contains("Unexpected error").contains("ERROR").doesNotContain("Zqxwv");
    }

    @RestController
    static class TestOnlyController {

        @GetMapping("/test/bad-request")
        String badRequest() {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid tag Zqxwv");
        }

        @GetMapping("/test/bad-parameter")
        String badParameter() {
            throw new org.apache.tomcat.util.http.InvalidParameterException("Zqxwv");
        }

        @GetMapping("/test/conflict")
        String conflict() {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "Zqxwv");
        }

        @GetMapping("/test/server-error")
        String serverError() {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "Zqxwv");
        }

        @GetMapping(value = "/test/json", produces = MediaType.APPLICATION_JSON_VALUE)
        String json() {
            return "{}";
        }

        @GetMapping("/test/busy")
        String busy(@RequestParam("provider") Provider provider, @RequestParam("reason") BusyReason reason) {
            throw new ProviderBusyException(provider, reason);
        }

        @GetMapping("/test/unavailable")
        String unavailable() {
            throw new ProviderUnavailableException(10);
        }

        @GetMapping("/test/timeout")
        String timeout() {
            throw new ProviderTimeoutException();
        }

        record Location(double latitude, double longitude) {
        }

        @PostMapping("/test/location")
        String location(@RequestBody Location location) {
            return "ok";
        }

        @GetMapping("/test/number")
        String number(@RequestParam("value") int value) {
            if (value < 0) {
                throw new IllegalArgumentException("secret detail: value must be positive");
            }
            return "ok";
        }

        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("secret detail at /internal/path");
        }
    }
}
