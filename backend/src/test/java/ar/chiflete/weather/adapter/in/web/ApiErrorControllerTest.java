package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import ar.chiflete.weather.adapter.in.web.model.Error;
import ar.chiflete.weather.adapter.in.web.model.Error.CodeEnum;
import jakarta.servlet.RequestDispatcher;

/**
 * Cuerpo de los errores que el contenedor resuelve sin pasar por Spring MVC (005, FR-027, FR-028).
 */
class ApiErrorControllerTest {

    private final ApiErrorController controller = new ApiErrorController();

    private ResponseEntity<Error> answer(Object status) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        if (status != null) {
            request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status);
        }
        request.setAttribute(RequestDispatcher.ERROR_MESSAGE, "Zqxwvtext /secret/path");
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/Zqxwvpath");
        return controller.error(request);
    }

    @ParameterizedTest(name = "{0}: INVALID_REQUEST con el mismo estado (005, FR-028)")
    @ValueSource(ints = {400, 404, 405, 406, 413, 414, 415, 431})
    void aClientErrorCarriesTheContractBody(int status) {
        ResponseEntity<Error> response = answer(status);

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull().extracting(Error::getCode).isEqualTo(CodeEnum.INVALID_REQUEST);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/json");
    }

    @ParameterizedTest(name = "{0}: sin cuerpo (005, FR-030)")
    @ValueSource(ints = {500, 502, 503})
    void anInternalErrorCarriesNoBody(int status) {
        ResponseEntity<Error> response = answer(status);

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody()).isNull();
    }

    @org.junit.jupiter.api.Test
    @DisplayName("Sin estado o con uno que no es de error, responde 500 sin cuerpo y sin repetir nada de la petición")
    void withoutAStatusItIsAnInternalError() {
        for (Object status : new Object[] {null, "texto", 200, 999}) {
            ResponseEntity<Error> response = answer(status);

            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(response.getBody()).isNull();
        }
    }
}
