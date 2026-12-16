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
 * Decisión de rutas y métodos del filtro de entrada (005, FR-027, FR-028, FR-080), en sus dos modos: el del
 * acceso de la API y el del acceso de operación (FR-041, FR-042). El orden completo de los rechazos, con el
 * servidor real, lo comprueban {@code UnexpectedRequestsContractTest} y {@code OperationsAccessTest}.
 */
class RequestGuardFilterTest {

    private static final String INVALID_REQUEST = "{\"code\":\"INVALID_REQUEST\"}";

    private final RequestGuardFilter filter = RequestGuardFilter.forApi();
    private final RequestGuardFilter operations = RequestGuardFilter.forOperations();

    private record Outcome(MockHttpServletResponse response, MockFilterChain chain) {
        boolean passed() {
            return chain.getRequest() != null;
        }
    }

    private Outcome run(MockHttpServletRequest request) throws Exception {
        return run(filter, request);
    }

    private static Outcome run(RequestGuardFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Outcome(response, chain);
    }

    @ParameterizedTest(name = "{0} {1}: sigue su curso (005, FR-027)")
    @CsvSource({
            "GET,/api/v1/cities", "HEAD,/api/v1/cities", "OPTIONS,/api/v1/cities",
            "GET,/api/v1/current-weather", "HEAD,/api/v1/daily-forecast", "OPTIONS,/api/v1/daily-forecast",
            "POST,/api/v1/nearest-city", "OPTIONS,/api/v1/nearest-city"})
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
            "GET,/actuator/healthy", "GET,/actuator/metricsx", "TRACE,/actuator/env",
            "GET,/actuator/health", "GET,/actuator/health/liveness", "GET,/actuator/metrics",
            "GET,/actuator/metrics/chiflete.requests.busy", "POST,/actuator/health", "OPTIONS,/actuator/metrics"})
    void anUnpublishedRouteIsNotFound(String method, String path) throws Exception {
        Outcome outcome = run(new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(404);
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
        assertThat(outcome.response().getHeader("Allow")).isNull();
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: sigue su curso (005, FR-040, FR-042)")
    @CsvSource({
            "GET,/actuator/health", "HEAD,/actuator/health", "OPTIONS,/actuator/health",
            "GET,/actuator/health/liveness", "GET,/actuator/health/readiness",
            "GET,/actuator/metrics", "HEAD,/actuator/metrics", "GET,/actuator/metrics/chiflete.requests.busy"})
    void anOperationalRouteWithAnAdmittedMethodProceeds(String method, String path) throws Exception {
        Outcome outcome = run(operations, new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isTrue();
        assertThat(outcome.response().getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: 405 con el Allow real (005, FR-027)")
    @CsvSource({
            "POST,/actuator/health", "PUT,/actuator/metrics", "DELETE,/actuator/metrics/jvm.memory.used",
            "PATCH,/actuator/health/liveness", "TRACE,/actuator/health", "PROPFIND,/actuator/metrics"})
    void anOperationalRouteWithAMethodItDoesNotAdmitIsRejected(String method, String path) throws Exception {
        Outcome outcome = run(operations, new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(405);
        assertThat(outcome.response().getHeader("Allow")).isEqualTo("GET, HEAD, OPTIONS");
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: un camino con segmentos de punto, parámetros o barras codificadas es 404 (005, FR-027, FR-042)")
    @CsvSource(delimiter = '|', textBlock = """
            GET | /actuator/metrics/../env
            GET | /actuator/metrics/../health
            GET | /actuator/metrics/..;/env
            GET | /actuator/metrics/%2e%2e/env
            GET | /actuator/metrics/%2E%2E/health
            GET | /actuator/metrics/.%2e/health
            GET | /actuator/health/./liveness
            GET | /actuator/health/..
            GET | /actuator/metrics/jvm.memory.used/..
            GET | /actuator/metrics/jvm.memory.used/.
            GET | /actuator/metrics/a%2Fb
            GET | /actuator/metrics/a%2fb
            GET | /actuator/metrics/%2e/jvm.memory.used
            GET | /actuator/metrics;x=1/jvm.memory.used
            GET | /actuator/metrics/jvm.memory.used;x=1
            HEAD | /actuator/health/..;/env
            OPTIONS | /actuator/metrics/../env
            POST | /actuator/metrics/../env
            """)
    void anAmbiguousPathInTheOperationsAccessIsNotFound(String method, String path) throws Exception {
        Outcome outcome = run(operations, new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(404);
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
    }

    @ParameterizedTest(name = "GET {0} en el acceso de operación: un punto dentro de un nombre no es un segmento de punto (005, FR-042)")
    @CsvSource({"/actuator/metrics/jvm.memory.used", "/actuator/metrics/a..b", "/actuator/health/liveness"})
    void dotsInsideANameAreNotDotSegments(String path) throws Exception {
        assertThat(run(operations, new MockHttpServletRequest("GET", path)).passed()).isTrue();
    }

    @ParameterizedTest(name = "GET {0} en el acceso de la API: un camino ambiguo sigue siendo 404 (005, FR-027)")
    @CsvSource({"/api/v1/cities/..", "/api/v1/x/../cities", "/api/v1/./cities", "/api/v1/cities;x=1",
            "/api/v1/%2e%2e/v1/cities", "/api/v1/cities%2F", "/api/v1/..;/cities"})
    void anAmbiguousPathInTheApiAccessIsNotFound(String path) throws Exception {
        Outcome outcome = run(new MockHttpServletRequest("GET", path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(404);
        assertThat(outcome.response().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @ParameterizedTest(name = "{0} {1} en el acceso de operación: 404 con cualquier método (005, FR-027, FR-042)")
    @CsvSource({
            "GET,/actuator", "GET,/actuator/", "GET,/actuator/env", "GET,/actuator/info", "GET,/actuator/healthy",
            "GET,/actuator/metricsx", "GET,/Actuator/health", "GET,/actuator/Health", "GET,/actuator/health;x=1",
            "GET,/actuator//health", "GET,/", "GET,/error", "GET,/nope", "POST,/error", "TRACE,/error",
            "TRACE,/actuator", "OPTIONS,/actuator", "PUT,/nope", "GET,/api/v1/cities", "POST,/api/v1/nearest-city"})
    void anyOtherRouteInTheOperationsAccessIsNotFound(String method, String path) throws Exception {
        Outcome outcome = run(operations, new MockHttpServletRequest(method, path));

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.response().getStatus()).isEqualTo(404);
        assertThat(outcome.response().getContentAsString()).isEqualTo(INVALID_REQUEST);
        assertThat(outcome.response().getHeader("Allow")).isNull();
    }

    @Test
    @DisplayName("En el acceso de operación el contenido declarado no llega a la ruta y la respuesta se entrega entera (005, FR-081)")
    void declaredContentIsHiddenFromTheOperationalRoutes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        request.setContentType("application/json");
        request.setContent("{\"x\":1}".getBytes());
        request.addHeader("Transfer-Encoding", "chunked");
        request.addHeader("Accept", "application/json");

        Outcome outcome = run(operations, request);

        assertThat(outcome.passed()).isTrue();
        jakarta.servlet.http.HttpServletRequest seen = (jakarta.servlet.http.HttpServletRequest) outcome.chain()
                .getRequest();
        assertThat(seen.getContentLengthLong()).isZero();
        assertThat(seen.getContentType()).isNull();
        assertThat(seen.getHeader("Transfer-Encoding")).isNull();
        assertThat(seen.getHeader("Accept")).isEqualTo("application/json");
        assertThat(java.util.Collections.list(seen.getHeaderNames())).containsExactly("Accept");
        assertThat(seen.getInputStream().read()).isEqualTo(-1);
        assertThat(seen.getReader().read()).isEqualTo(-1);
        assertThat(outcome.response().getHeader("Connection")).isEqualTo("close");
        assertThat(outcome.response().isCommitted()).isTrue();
    }

    @Test
    @DisplayName("Sin contenido la petición a una ruta de operación pasa tal cual y sin cortar la conexión (005, FR-081)")
    void withoutContentTheOperationalRequestIsUntouched() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/metrics");

        Outcome outcome = run(operations, request);

        assertThat(outcome.chain().getRequest()).isSameAs(request);
        assertThat(outcome.response().getHeader("Connection")).isNull();
    }

    @Test
    @DisplayName("TRACE nunca llega al servlet, que repetiría las cabeceras de la petición (005, FR-027)")
    void traceNeverReachesTheServlet() throws Exception {
        for (RequestGuardFilter each : new RequestGuardFilter[] {filter, operations}) {
            for (String path : new String[] {"/api/v1/cities", "/actuator/health", "/nope"}) {
                MockHttpServletRequest request = new MockHttpServletRequest("TRACE", path);
                request.addHeader("Authorization", "Zqxwvtext");

                Outcome outcome = run(each, request);

                assertThat(outcome.passed()).as(path).isFalse();
                assertThat(outcome.response().getStatus()).isIn(404, 405);
                assertThat(outcome.response().getContentAsString()).doesNotContain("Zqxwvtext");
            }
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
