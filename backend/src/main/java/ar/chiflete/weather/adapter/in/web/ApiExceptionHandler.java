package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ar.chiflete.weather.adapter.in.web.model.Error;
import ar.chiflete.weather.adapter.in.web.model.Error.CodeEnum;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Traduce las excepciones a las respuestas de error del contrato. Los cuerpos solo llevan
 * {@code code}: nunca trazas, rutas ni mensajes (FR-023, Principio IV).
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler({
            ServletRequestBindingException.class,
            TypeMismatchException.class,
            IllegalArgumentException.class})
    ResponseEntity<Error> invalidRequest(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, CodeEnum.INVALID_REQUEST);
    }

    /**
     * Cuerpo JSON ilegible: su mensaje puede contener la ubicación del usuario, por eso se responde
     * sin registrarlo (002, research R11). Si lo ilegible es que el contenido pasó del límite, que la
     * lectura acotada corta, es un 413 (005, FR-020), que prevalece sobre el 400 (FR-080).
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Error> unreadableContent(HttpMessageNotReadableException ex, HttpServletResponse response)
            throws IOException {
        if (ContentTooLargeException.isCausedBy(ex)) {
            ContentRejection.send(response, HttpStatus.PAYLOAD_TOO_LARGE);
            return null;
        }
        return error(HttpStatus.BAD_REQUEST, CodeEnum.INVALID_REQUEST);
    }

    /** Contenido que no se declara como JSON (005, FR-022): se rechaza sin leerlo ni esperarlo (FR-021). */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    void unsupportedMediaType(HttpServletResponse response) throws IOException {
        ContentRejection.send(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(NoCityFoundException.class)
    ResponseEntity<Error> noCityFound(NoCityFoundException ex) {
        return error(HttpStatus.NOT_FOUND, CodeEnum.NO_CITY_FOUND);
    }

    /** Tope alcanzado o cupo agotado: no es un fallo del proveedor ni un error propio (005, FR-009). */
    @ExceptionHandler(ProviderBusyException.class)
    ResponseEntity<Error> serviceBusy(ProviderBusyException ex) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, CodeEnum.SERVICE_BUSY);
    }

    @ExceptionHandler(ProviderUnavailableException.class)
    ResponseEntity<Error> providerUnavailable(ProviderUnavailableException ex) {
        return error(HttpStatus.BAD_GATEWAY, CodeEnum.PROVIDER_UNAVAILABLE);
    }

    @ExceptionHandler(ProviderTimeoutException.class)
    ResponseEntity<Error> providerTimeout(ProviderTimeoutException ex) {
        return error(HttpStatus.GATEWAY_TIMEOUT, CodeEnum.PROVIDER_TIMEOUT);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Void> unexpected(Exception ex) {
        // Solo el tipo y el origen: el mensaje podría contener datos de la petición (Principio V).
        StackTraceElement origin = ex.getStackTrace().length > 0 ? ex.getStackTrace()[0] : null;
        log.atError()
                .addKeyValue("exception", ex.getClass().getName())
                .addKeyValue("origin", String.valueOf(origin))
                .log("Unexpected error");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }

    static ResponseEntity<Error> error(HttpStatus status, CodeEnum code) {
        return ResponseEntity.status(status).body(new Error(code));
    }
}
