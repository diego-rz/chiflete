package ar.chiflete.weather.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Las cuatro operaciones de la API y lo que se comprueba de sus respuestas, para las pruebas de uso
 * de los proveedores (005). Trabaja siempre con el contrato HTTP, no con clases internas.
 */
public final class UsageTestSupport {

    /** Las operaciones, con el proveedor que usa cada una. */
    public enum Op {
        /** Open-Meteo, 1 llamada. */
        SEARCH,
        /** Open-Meteo, 1 llamada. */
        CURRENT,
        /** Open-Meteo, 1 llamada. */
        FORECAST,
        /** GeoNames (3 créditos) y Open-Meteo (1 llamada). */
        LOCATION
    }

    /** Las que solo usan Open-Meteo, en el orden en que se reparten las demandas. */
    public static final Op[] DIRECT = {Op.SEARCH, Op.CURRENT, Op.FORECAST};

    public record Reply(int status, String body) {
    }

    private static final AtomicInteger CITY = new AtomicInteger();

    private final MockMvc mvc;

    public UsageTestSupport(MockMvc mvc) {
        this.mvc = mvc;
    }

    /**
     * Coordenadas nuevas en cada llamada, como las de una ciudad distinta cada vez: las
     * respuestas guardadas por ciudad (US8) no pueden aliviar una demanda que se mide contra los
     * topes.
     */
    private static String freshLatitude() {
        int n = CITY.getAndIncrement();
        return String.format(Locale.ROOT, "%.2f", -60 + (n % 12000) * 0.01);
    }

    /** La petición de cada operación; las de clima y pronóstico llevan coordenadas nuevas cada vez. */
    public static MockHttpServletRequestBuilder request(Op op) {
        return switch (op) {
            case SEARCH -> get("/api/v1/cities").param("query", "cordoba");
            case CURRENT -> get("/api/v1/current-weather").param("latitude", freshLatitude())
                    .param("longitude", "-64.18");
            case FORECAST -> get("/api/v1/daily-forecast").param("latitude", freshLatitude())
                    .param("longitude", "-64.18");
            case LOCATION -> post("/api/v1/nearest-city").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"latitude\":-31.42,\"longitude\":-64.18}");
        };
    }

    public Reply send(Op op) {
        try {
            MvcResult result = mvc.perform(request(op)).andReturn();
            return new Reply(result.getResponse().getStatus(),
                    result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("La petición no llegó a responderse", e);
        }
    }

    /** Envía {@code count} peticiones de Open-Meteo y devuelve cuántas se atendieron (200). Las demás deben ser 503. */
    public int attemptDirect(int count) {
        int served = 0;
        for (int i = 0; i < count; i++) {
            Reply reply = send(DIRECT[i % DIRECT.length]);
            if (reply.status() == 200) {
                served++;
            } else {
                assertBusy(reply);
            }
        }
        return served;
    }

    /** Lo mismo con ubicaciones. */
    public int attemptLocations(int count) {
        int served = 0;
        for (int i = 0; i < count; i++) {
            Reply reply = send(Op.LOCATION);
            if (reply.status() == 200) {
                served++;
            } else {
                assertBusy(reply);
            }
        }
        return served;
    }

    public static List<Op> cycle(int count, Op... operations) {
        List<Op> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(operations[i % operations.length]);
        }
        return result;
    }

    // ---- Comprobaciones ----

    public static void assertBusy(Reply reply) {
        assertThat(reply.status()).as("estado de una petición válida que no se atiende: %s", reply.body())
                .isEqualTo(503);
        assertJson(reply.body(), "{\"code\":\"SERVICE_BUSY\"}");
    }

    public static void assertStatus(Reply reply, int status, String code) {
        assertThat(reply.status()).as("respuesta: %s", reply.body()).isEqualTo(status);
        assertJson(reply.body(), "{\"code\":\"" + code + "\"}");
    }

    private static void assertJson(String actual, String expected) {
        try {
            JSONAssert.assertEquals(expected, actual, true);
        } catch (Exception | AssertionError e) {
            throw new AssertionError("Cuerpo esperado " + expected + " pero fue '" + actual + "'", e);
        }
    }

    /**
     * Mayor número de instantes que caben en un período de {@code period}: dos instantes separados
     * por exactamente {@code period} ya no comparten período.
     */
    public static int maxInAnyPeriod(List<Instant> instants, Duration period) {
        List<Instant> sorted = new ArrayList<>(instants);
        Collections.sort(sorted);
        int best = 0;
        int first = 0;
        for (int last = 0; last < sorted.size(); last++) {
            while (Duration.between(sorted.get(first), sorted.get(last)).compareTo(period) >= 0) {
                first++;
            }
            best = Math.max(best, last - first + 1);
        }
        return best;
    }
}
