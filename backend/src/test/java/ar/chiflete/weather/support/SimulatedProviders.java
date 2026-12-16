package ar.chiflete.weather.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import org.springframework.test.context.DynamicPropertyRegistry;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Open-Meteo y GeoNames simulados con el {@code HttpServer} del JDK, sin red: se ejercitan los
 * clientes HTTP reales. Cuenta las llamadas que recibe cada proveedor, con el instante del reloj de
 * pruebas en que empezaron y en que terminaron, y permite elegir qué responde y cuánto tarda
 * (en tiempo del reloj de pruebas, que se avanza dentro de la llamada).
 *
 * <p>Usa solo las fixtures capturadas de {@code src/test/resources}; no hay credenciales.
 */
public final class SimulatedProviders implements AutoCloseable {

    public enum Target {
        OPEN_METEO, GEONAMES
    }

    /** Una llamada recibida: cuándo empezó y cuándo terminó según el reloj de pruebas. */
    public record Call(Target target, String path, Instant start, Instant end) {
    }

    /** Qué responde un proveedor. */
    @FunctionalInterface
    public interface Behavior {

        void respond(HttpExchange exchange, byte[] okBody) throws IOException, InterruptedException;
    }

    public static final String OPEN_METEO_GET = "/v1/get";
    public static final String GEONAMES_NEARBY = "/findNearbyPlaceNameJSON";

    /** Tiempo máximo que una llamada retenida espera a que la prueba la libere. */
    private static final long HOLD_LIMIT_SECONDS = 60;

    private final HttpServer server;
    private final Map<String, byte[]> fixtures = new ConcurrentHashMap<>();
    private final Map<String, Behavior> behaviors = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Call> calls = new ConcurrentLinkedQueue<>();
    private final Map<Target, AtomicInteger> arrivals = new ConcurrentHashMap<>();
    private volatile BiFunction<Target, String, Duration> delay = (target, path) -> Duration.ZERO;
    /** El reloj de la aplicación (con el que se anotan las llamadas); hasta que la prueba lo indique, uno propio. */
    private volatile MutableClock clock = new MutableClock(MutableClockConfiguration.START);

    public SimulatedProviders() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo abrir el proveedor simulado", e);
        }
        // Un hilo por petición: las llamadas retenidas no bloquean a las demás.
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        for (Target target : Target.values()) {
            arrivals.put(target, new AtomicInteger());
        }
        server.createContext("/v1/search", ex -> handle(Target.OPEN_METEO, ex));
        server.createContext("/v1/forecast", ex -> handle(Target.OPEN_METEO, ex));
        server.createContext(OPEN_METEO_GET, ex -> handle(Target.OPEN_METEO, ex));
        server.createContext(GEONAMES_NEARBY, ex -> handle(Target.GEONAMES, ex));
        server.start();
    }

    /**
     * El servidor arranca antes que el contexto de Spring, así que el reloj de la aplicación se
     * entrega después ({@code @Autowired MutableClock}, en {@code @BeforeEach}).
     */
    public void useClock(MutableClock clock) {
        this.clock = clock;
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Apunta los tres proveedores al servidor simulado con las propiedades que ya usa el proyecto. */
    public void register(DynamicPropertyRegistry properties, String geonamesUsername) {
        String url = url();
        properties.add("chiflete.open-meteo.geocoding-url", () -> url);
        properties.add("chiflete.open-meteo.forecast-url", () -> url);
        properties.add("chiflete.geonames.url", () -> url);
        properties.add("chiflete.geonames.username", () -> geonamesUsername);
    }

    // ---- Estado observable ----

    /** Llamadas que empezaron, incluidas las que todavía no terminaron. */
    public int arrivals(Target target) {
        return arrivals.get(target).get();
    }

    /** Llamadas recibidas cuya duración ya transcurrió en el reloj de pruebas, en el orden en que llegaron. */
    public List<Call> calls(Target target) {
        List<Call> result = new ArrayList<>();
        for (Call call : calls) {
            if (call.target() == target) {
                result.add(call);
            }
        }
        return result;
    }

    /** Vuelve al estado inicial: sin llamadas, todo responde bien y nada tarda. */
    public void reset() {
        calls.clear();
        behaviors.clear();
        arrivals.values().forEach(counter -> counter.set(0));
        delay = (target, path) -> Duration.ZERO;
    }

    // ---- Configuración ----

    /** Todo lo que recibe {@code target} se responde con {@code behavior}. */
    public void respondWith(Target target, Behavior behavior) {
        behaviors.put(target + "*", behavior);
    }

    /** Solo las llamadas de {@code target} a {@code path} (tiene prioridad sobre {@link #respondWith}). */
    public void respondWith(Target target, String path, Behavior behavior) {
        behaviors.put(target + path, behavior);
    }

    /** Cuánto dura cada llamada, en tiempo del reloj de pruebas: se avanza dentro de la llamada. */
    public void delays(BiFunction<Target, String, Duration> delay) {
        this.delay = delay;
    }

    // ---- Comportamientos ----

    public static Behavior ok() {
        return (exchange, okBody) -> send(exchange, 200, okBody, null);
    }

    /** Estado HTTP y cuerpo JSON dados, con la cabecera {@code X-RateLimit-Window} si se indica. */
    public static Behavior reply(int status, String json, String rateLimitWindow) {
        return (exchange, okBody) -> send(exchange, status, json.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                rateLimitWindow);
    }

    /** Responde con una fixture de {@code src/test/resources} (p. ej. {@code /openmeteo/error-429-minutely.json}). */
    public static Behavior fixture(int status, String resource, String rateLimitWindow) {
        byte[] body = read(resource);
        return (exchange, okBody) -> send(exchange, status, body, rateLimitWindow);
    }

    /**
     * Retiene la llamada hasta que {@code release} se libere y entonces responde bien. Si el cliente
     * ya se rindió, el error de escritura se ignora.
     */
    public static Behavior holdThenOk(CountDownLatch release) {
        return (exchange, okBody) -> {
            release.await(HOLD_LIMIT_SECONDS, TimeUnit.SECONDS);
            try {
                send(exchange, 200, okBody, null);
            } catch (IOException clientGone) {
                // El cliente agotó su tiempo y cerró la conexión: es lo que se quería provocar.
            }
        };
    }

    // ---- Internos ----

    private void handle(Target target, HttpExchange exchange) throws IOException {
        arrivals.get(target).incrementAndGet();
        MutableClock clock = this.clock;
        String path = exchange.getRequestURI().getPath();
        Instant start = clock.instant();
        try {
            clock.advance(delay.apply(target, path));
            // Se anota antes de responder: cuando el cliente recibe la respuesta, la llamada ya consta.
            calls.add(new Call(target, path, start, clock.instant()));
            Behavior behavior = behaviors.getOrDefault(target + path, behaviors.getOrDefault(target + "*", ok()));
            behavior.respond(exchange, okBody(path, exchange.getRequestURI().getRawQuery()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // El cliente se fue antes de recibir la respuesta.
        } finally {
            exchange.close();
        }
    }

    private byte[] okBody(String path, String rawQuery) {
        String resource = switch (path) {
            case "/v1/search" -> "/openmeteo/search-cordoba.json";
            case "/v1/forecast" -> rawQuery != null && rawQuery.contains("daily=")
                    ? "/openmeteo/daily-cordoba.json"
                    : "/openmeteo/forecast-cordoba.json";
            case OPEN_METEO_GET -> "/openmeteo/get-cordoba.json";
            default -> "/geonames/nearby-cordoba.json";
        };
        return fixtures.computeIfAbsent(resource, SimulatedProviders::read);
    }

    private static void send(HttpExchange exchange, int status, byte[] body, String rateLimitWindow)
            throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (rateLimitWindow != null) {
            exchange.getResponseHeaders().add("X-RateLimit-Window", rateLimitWindow);
        }
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    static byte[] read(String resource) {
        try (InputStream in = SimulatedProviders.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Falta la fixture " + resource);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer la fixture " + resource, e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
