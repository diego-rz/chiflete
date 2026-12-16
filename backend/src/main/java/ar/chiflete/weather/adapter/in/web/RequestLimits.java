package ar.chiflete.weather.adapter.in.web;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import ar.chiflete.weather.adapter.in.web.api.CitiesApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Límite del contenido de las peticiones, 1024 bytes como máximo en la única operación que lo acepta
 * (005, FR-020 a FR-022, research R8, ADR 0006), y comprobación de los parámetros de consulta
 * (FR-023, FR-024, FR-079, research R9).
 *
 * <ul>
 *   <li>Como interceptor se ejecuta cuando Spring ya eligió la operación, así que el 404, el 405, el 415
 *       y el 406 se decidieron antes (FR-080). En la operación de ubicación rechaza con 413 el tamaño
 *       declarado mayor que el límite sin esperar a que llegue el contenido. En las de lectura rechaza
 *       con 400 la consulta con codificación no válida o con parámetros que no cumplen el formato
 *       ({@link QueryParameters}).
 *   <li>Como {@code RequestBodyAdvice}, acota la lectura cuando no se declara el tamaño: nunca se piden
 *       más de {@code MAX_CONTENT_BYTES + 1} bytes y, al pasar del límite, la lectura se corta con
 *       {@link ContentTooLargeException}. La memoria no depende de lo que el cliente ofrezca. Solo
 *       después de leer el contenido se comprueba la codificación de la consulta de esa operación: el
 *       413 prevalece sobre el 400 (FR-080).
 * </ul>
 */
@ControllerAdvice
public class RequestLimits extends RequestBodyAdviceAdapter implements HandlerInterceptor {

    /** Tamaño máximo del contenido, en bytes (FR-020). */
    static final int MAX_CONTENT_BYTES = 1024;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String method = request.getMethod();
        if (CitiesApi.PATH_FIND_NEAREST_CITY.equals(request.getRequestURI())) {
            if (method.equals("POST") && request.getContentLengthLong() > MAX_CONTENT_BYTES) {
                ContentRejection.send(response, HttpStatus.PAYLOAD_TOO_LARGE);
                return false;
            }
        } else if (method.equals("GET") || method.equals("HEAD")) {
            // OPTIONS no es una operación: se responde con el Allow aunque la consulta no sea válida.
            QueryParameters.validate(request.getRequestURI(), request.getQueryString());
        }
        return true;
    }

    @Override
    public boolean supports(MethodParameter methodParameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    /** La consulta de la operación de ubicación, que no usa, también debe estar bien codificada (FR-079). */
    @Override
    public Object afterBodyRead(Object body, HttpInputMessage inputMessage, MethodParameter parameter,
            Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        if (RequestContextHolder.currentRequestAttributes() instanceof ServletRequestAttributes attributes) {
            QueryParameters.decode(attributes.getRequest().getQueryString());
        }
        return body;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter,
            Type targetType, Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        InputStream bounded = new BoundedInputStream(inputMessage.getBody(), MAX_CONTENT_BYTES);
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return bounded;
            }

            @Override
            public HttpHeaders getHeaders() {
                return inputMessage.getHeaders();
            }
        };
    }

    /**
     * Deja pasar hasta {@code limit} bytes. Pide como mucho uno más, justo el que prueba que el
     * contenido se pasa, y entonces falla; nunca lee por delante.
     */
    static final class BoundedInputStream extends FilterInputStream {

        private final int limit;
        private int count;

        BoundedInputStream(InputStream in, int limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = in.read();
            if (value >= 0) {
                advance(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            int read = in.read(buffer, offset, Math.min(length, limit + 1 - count));
            if (read > 0) {
                advance(read);
            }
            return read;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0) {
                return 0;
            }
            // Saltar también es leer: se hace con lectura acotada, no con el salto del flujo de abajo.
            byte[] discard = new byte[(int) Math.min(n, 512)];
            int read = read(discard, 0, discard.length);
            return Math.max(read, 0);
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        private void advance(int read) throws IOException {
            count += read;
            if (count > limit) {
                throw new ContentTooLargeException();
            }
        }
    }
}
