package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import ar.chiflete.weather.adapter.in.web.api.CitiesApi;
import ar.chiflete.weather.adapter.in.web.api.WeatherApi;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Primera decisión sobre cada petición: qué rutas se publican y con qué métodos (005, FR-027, FR-028,
 * FR-080, research R9). Lo que decide queda por delante de Spring MVC, que no ve lo que el contenedor
 * resuelve solo ni elige el estado cuando hay varios motivos:
 *
 * <ul>
 *   <li>Una ruta que no es de las publicadas responde 404 con cualquier método, también OPTIONS y TRACE
 *       y sea cual sea el formato pedido, antes que cualquier otro motivo.
 *   <li>Un método que la ruta publicada no admite responde 405, antes que el tipo, el formato, el tamaño
 *       y los parámetros. HEAD acompaña a GET; OPTIONS lo responde Spring MVC con el {@code Allow} real.
 *   <li>TRACE nunca llega al servlet, que repetiría las cabeceras de la petición en la respuesta: ninguna
 *       ruta lo admite, así que es un 404 o un 405.
 * </ul>
 *
 * <p>Tiene dos modos, uno por acceso (005, FR-040 a FR-042, research R11):
 *
 * <ul>
 *   <li>{@link #forApi()}, en el acceso de la API: publica las rutas del contrato. Salud y métricas no
 *       están, así que responden 404.
 *   <li>{@link #forOperations()}, en el acceso de operación, que es otro contexto web y al que no llegan
 *       los filtros de la aplicación: publica solo {@code /actuator/health} y {@code /actuator/metrics},
 *       con lo que cuelga de ellas, y solo con GET, HEAD y OPTIONS. Todo lo demás, el índice de Actuator
 *       y {@code /error} incluidos, es un 404.
 * </ul>
 *
 * <p>Las rutas de la API son las constantes {@code PATH_*} que genera {@code contract/openapi.yaml}: una
 * ruta nueva del contrato se publica sin tocar este filtro. Se compara la ruta tal como llega, sin
 * normalizar: una variante (barra final, parámetros de ruta, codificada) no es la ruta publicada.
 *
 * <p>Toda respuesta del acceso de la API que llega a este filtro lleva {@code Cache-Control: no-store}, una
 * sola vez, también la que entrega el propio filtro o la que resuelve el contenedor después (005, FR-071): el
 * único plazo de lo que se reutiliza es el de las respuestas guardadas del backend (FR-061). Se fija antes
 * de decidir nada y {@link ContentRejection} solo vacía el cuerpo (no las cabeceras), así que no se pierde.
 * Quedan fuera los rechazos del propio conector, que se producen antes de cualquier filtro (ruta o consulta
 * con caracteres no válidos o codificación rota, barra codificada ({@code %2F}), petición sin {@code Host} o
 * con cabeceras desmesuradas, versión de protocolo no admitida, {@code CONNECT} y {@code OPTIONS *}):
 * entregan una página de error mínima del contenedor, sin datos de la petición. Salud y métricas, que son
 * del acceso de operación, no son la API y no lo llevan.
 *
 * <p>La respuesta lleva el cuerpo del contrato y se entrega antes de volver al contenedor (ver
 * {@link ContentRejection}); {@code Connection: close} solo si la petición trae un contenido que no se
 * va a leer (FR-081). Nada de la petición se registra.
 */
public class RequestGuardFilter extends OncePerRequestFilter {

    /** Métodos que admite una ruta publicada y su cabecera {@code Allow}. */
    private record Route(Set<String> methods, String allow) {
    }

    private static final Route READ = new Route(Set.of("GET", "HEAD", "OPTIONS"), "GET, HEAD, OPTIONS");
    private static final Route LOCATION = new Route(Set.of("POST", "OPTIONS"), "POST, OPTIONS");

    private static final Map<String, Route> API_ROUTES = Map.of(
            CitiesApi.PATH_SEARCH_CITIES, READ,
            WeatherApi.PATH_GET_CURRENT_WEATHER, READ,
            WeatherApi.PATH_GET_DAILY_FORECAST, READ,
            CitiesApi.PATH_FIND_NEAREST_CITY, LOCATION);

    /** Salud y métricas, y lo que cuelga de ellas (grupos de salud, métricas por nombre). */
    private static final Set<String> OPERATIONAL_ROOTS = Set.of("/actuator/health", "/actuator/metrics");

    private final Map<String, Route> routes;
    private final Set<String> roots;
    /** Ninguna ruta publicada acepta contenido: la petición pasa sin él (FR-081). */
    private final boolean hidesContent;
    /** Es el filtro de la API: sus respuestas no se guardan fuera del backend (FR-071). */
    private final boolean noStore;

    private RequestGuardFilter(Map<String, Route> routes, Set<String> roots, boolean hidesContent, boolean noStore) {
        this.routes = routes;
        this.roots = roots;
        this.hidesContent = hidesContent;
        this.noStore = noStore;
    }

    /** El filtro del acceso de la API: las rutas del contrato. */
    public static RequestGuardFilter forApi() {
        return new RequestGuardFilter(API_ROUTES, Set.of(), false, true);
    }

    /** El filtro del acceso de operación: salud y métricas, solo de lectura. */
    public static RequestGuardFilter forOperations() {
        return new RequestGuardFilter(Map.of(), OPERATIONAL_ROOTS, true, false);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        Route route = routeOf(path);

        if (noStore) {
            // setHeader y no addHeader: una sola vez, aunque otro componente la fije después con el mismo valor.
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        }
        if (route == null) {
            reject(request, response, HttpStatus.NOT_FOUND, null);
        } else if (!route.methods().contains(method)) {
            reject(request, response, HttpStatus.METHOD_NOT_ALLOWED, route.allow());
        } else if (hidesContent && hasContent(request)) {
            passWithoutContent(request, response, chain);
        } else {
            chain.doFilter(request, response);
        }
    }

    /**
     * La ruta no acepta contenido y el cliente lo declara o lo envía: no se lee (FR-081). Se responde con la
     * petición sin contenido y {@code Connection: close}, y la respuesta, completa y con su tamaño, se entrega
     * antes de volver al contenedor, que si no esperaría el contenido que no llega (ver
     * {@link ContentRejection}). Salud y métricas son respuestas pequeñas: se guardan enteras para ello.
     */
    private static void passWithoutContent(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        response.setHeader("Connection", "close");
        ContentCachingResponseWrapper complete = new ContentCachingResponseWrapper(response);
        chain.doFilter(new ContentlessRequest(request), complete);
        complete.copyBodyToResponse();
        response.flushBuffer();
    }

    /** La ruta publicada que corresponde a la petición, o nulo si no es de las que publica este acceso. */
    private Route routeOf(String path) {
        if (isAmbiguous(path)) {
            return null;
        }
        Route route = routes.get(path);
        if (route != null) {
            return route;
        }
        for (String root : roots) {
            if (path.equals(root) || path.startsWith(root + "/")) {
                return READ;
            }
        }
        return null;
    }

    /**
     * El camino pide algo que el contenedor resolvería a otra ruta: parámetros de ruta ({@code ;}), una barra o un
     * punto codificados ({@code %2f}, {@code %2e}) o un segmento {@code .} o {@code ..}. Se compara la ruta tal
     * como llega, así que una de estas formas no es la publicada: es un 404 (005, FR-027).
     */
    private static boolean isAmbiguous(String path) {
        if (path.indexOf(';') >= 0) {
            return true;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.contains("%2e") || lower.contains("%2f")) {
            return true;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.equals(".") || segment.equals("..")) {
                return true;
            }
        }
        return false;
    }

    private static void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
            String allow) throws IOException {
        ContentRejection.send(response, status, hasContent(request), allow);
    }

    /** La petición declara contenido o lo envía por partes: nadie va a leerlo. */
    private static boolean hasContent(HttpServletRequest request) {
        return request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null;
    }
}
