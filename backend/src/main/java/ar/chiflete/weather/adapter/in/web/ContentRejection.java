package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Respuesta de rechazo por el contenido de la petición (413 y 415, FR-020 a FR-022, FR-028). Se
 * escribe y se entrega al cliente <b>antes</b> de volver al contenedor: al terminar la petición,
 * Tomcat descarta primero el contenido que no se leyó, y un cliente que declaró un tamaño y no lo
 * envía dejaría la respuesta retenida (FR-021). Lleva el tamaño y {@code Connection: close}, así que
 * el cliente no necesita el cierre del flujo para darla por completa y el contenedor corta la
 * conexión en lugar de seguir recibiendo.
 */
final class ContentRejection {

    /** El único cuerpo de error del contrato para estos rechazos: solo el código. */
    private static final byte[] BODY = "{\"code\":\"INVALID_REQUEST\"}".getBytes(StandardCharsets.UTF_8);

    private ContentRejection() {
    }

    static void send(HttpServletResponse response, HttpStatus status) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.resetBuffer();
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setContentLength(BODY.length);
        response.setHeader("Connection", "close");
        response.getOutputStream().write(BODY);
        response.flushBuffer();
    }
}
