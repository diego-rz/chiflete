package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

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
 *   <li>TRACE nunca llega al servlet, que repetiría las cabeceras de la petición en la respuesta.
 * </ul>
 *
 * <p>Las rutas son las constantes {@code PATH_*} que genera {@code contract/openapi.yaml}: una ruta
 * nueva del contrato se publica sin tocar este filtro. Se compara la ruta tal como llega, sin
 * normalizar: una variante (barra final, parámetros de ruta, codificada) no es la ruta publicada.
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

    private static final Map<String, Route> ROUTES = Map.of(
            CitiesApi.PATH_SEARCH_CITIES, READ,
            WeatherApi.PATH_GET_CURRENT_WEATHER, READ,
            WeatherApi.PATH_GET_DAILY_FORECAST, READ,
            CitiesApi.PATH_FIND_NEAREST_CITY, LOCATION);

    /** Salud y métricas comparten el puerto de la API hasta que pasen al de operación. */
    private static final Set<String> OPERATIONAL = Set.of("/actuator/health", "/actuator/metrics");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        Route route = ROUTES.get(path);

        if (route == null && !isOperational(path)) {
            reject(request, response, HttpStatus.NOT_FOUND, null);
        } else if (route != null && !route.methods().contains(method)) {
            reject(request, response, HttpStatus.METHOD_NOT_ALLOWED, route.allow());
        } else if (method.equals("TRACE")) {
            reject(request, response, HttpStatus.METHOD_NOT_ALLOWED, null);
        } else {
            chain.doFilter(request, response);
        }
    }

    private static boolean isOperational(String path) {
        for (String root : OPERATIONAL) {
            if (path.equals(root) || path.startsWith(root + "/")) {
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
