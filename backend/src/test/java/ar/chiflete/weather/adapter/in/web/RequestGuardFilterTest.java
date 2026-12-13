package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Decisión de rutas y métodos del filtro de entrada (005, FR-027, FR-028, FR-080). El orden completo de
 * los rechazos, con el servidor real, lo comprueba {@code UnexpectedRequestsContractTest}.
 */
class RequestGuardFilterTest {

    private static final String INVALID_REQUEST = "{\"code\":\"INVALID_REQUEST\"}";

    private final RequestGuardFilter filter = new RequestGuardFilter();

    private record Outcome(MockHttpServletResponse response, MockFilterChain chain) {
        boolean passed() {
            return chain.getRequest() != null;
        }
    }

    private Outcome run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Outcome(response, chain);
    }

    @ParameterizedTest(name = "{0} {1}: sigue su curso (005, FR-027)")
    @CsvSource({
            "GET,/api/v1/cities", "HEAD,/api/v1/cities", "OPTIONS,/api/v1/cities",
            "GET,/api/v1/current-weather", "HEAD,/api/v1/daily-forecast", "OPTIONS,/api/v1/daily-forecast",
            "POST,/api/v1/nearest-city", "OPTIONS,/api/v1/nearest-city",
            "GET,/actuator/health", "GET,/actuator/health/liveness", "GET,/actuator/metrics",
            "GET,/actuator/metrics/chiflete.requests.busy"})
    void aPublishedRouteWithAnAdmittedMethodProceeds(String method, String path) throws Exception {
        Outcome outcome = run(new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isTrue();
        assertThat(outcome.response().getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0} {1}: 405 con el Allow real (005, FR-027, FR-028)")
    @CsvSource(delimiter = '|', textBlock = """
            POST | /api/v1/cities | GET, HEAD, OPTIONS
            PUT | /api/v1/current-weather | GET, HEAD, OPTIONS
            DELETE | /api/v1/daily-forecast | GET, HEAD, OPTIONS
            PROPFIND | /api/v1/cities | GET, HEAD, OPTIONS
            get | /api/v1/cities | GET, HEAD, OPTIONS
            GET | /api/v1/nearest-city | POST, OPTIONS
            HEAD | /api/v1/nearest-city | POST, OPTIONS
            PUT | /api/v1/nearest-city | POST, OPTIONS
            TRACE | /api/v1/cities | GET, HEAD, OPTIONS
            TRACE | /api/v1/nearest-city | POST, OPTIONS
            """)
    void aMethodTheRouteDoesNotAdmitIsRejected(String method, String path, String allow) throws Exception {
        Outcome outcome = run(new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(405);
        assertThat(outcome.response().getHeader("Allow")).isEqualTo(allow);
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
        assertThat(outcome.response().getContentType()).startsWith("application/json");
    }

    @ParameterizedTest(name = "{0} {1}: 404 con cualquier método (005, FR-027, FR-028, FR-080)")
    @CsvSource({
            "GET,/", "GET,/nope", "OPTIONS,/nope", "TRACE,/nope", "POST,/nope", "PROPFIND,/error",
            "GET,/error", "GET,/api", "GET,/api/", "GET,/api/v1/", "GET,/api/v1/cities/", "GET,/api/v1/cities/1",
            "GET,/api/v1/cities;x=1", "GET,/api/v1/%63ities", "GET,/api/V1/cities", "GET,/api//v1/cities",
            "GET,/actuator", "GET,/actuator/env", "GET,/actuator/beans", "GET,/actuator/loggers",
            "GET,/actuator/healthy", "GET,/actuator/metricsx", "TRACE,/actuator/env"})
    void anUnpublishedRouteIsNotFound(String method, String path) throws Exception {
        Outcome outcome = run(new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(404);
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
        assertThat(outcome.response().getHeader("Allow")).isNull();
    }

    @Test
    @DisplayName("TRACE nunca llega al servlet, que repetiría las cabeceras de la petición (005, FR-027)")
    void traceNeverReachesTheServlet() throws Exception {
        for (String path : new String[] {"/api/v1/cities", "/actuator/health", "/nope"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("TRACE", path);
            request.addHeader("Authorization", "Zqxwvtext");

            Outcome outcome = run(request);

            assertThat(outcome.passed()).as(path).isFalse();
            assertThat(outcome.response().getStatus()).isIn(404, 405);
            assertThat(outcome.response().getContentAsString()).doesNotContain("Zqxwvtext");
        }
    }

    @Test
    @DisplayName("Con contenido sin leer la respuesta corta la conexión; sin contenido la deja abierta (005, FR-081)")
    void theConnectionIsClosedOnlyWhenThereIsUnreadContent() throws Exception {
        MockHttpServletRequest declared = new MockHttpServletRequest("PUT", "/api/v1/cities");
        declared.setContent(new byte[10]);
        MockHttpServletRequest chunked = new MockHttpServletRequest("PUT", "/nope");
        chunked.addHeader("Transfer-Encoding", "chunked");
        MockHttpServletRequest none = new MockHttpServletRequest("PUT", "/api/v1/cities");

        assertThat(run(declared).response().getHeader("Connection")).isEqualTo("close");
        assertThat(run(chunked).response().getHeader("Connection")).isEqualTo("close");
        assertThat(run(none).response().getHeader("Connection")).isNull();
    }

    @Test
    @DisplayName("La respuesta se entrega antes de volver al contenedor (005, FR-021, FR-081)")
    void theResponseIsDeliveredBeforeReturning() throws Exception {
        Outcome outcome = run(new MockHttpServletRequest("PUT", "/nope"));

        assertThat(outcome.response().isCommitted()).isTrue();
    }
}
