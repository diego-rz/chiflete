package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;
import java.util.Set;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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

    /**
     * Método no admitido (005, FR-027): lo normal es que el filtro de entrada ya lo haya respondido
     * ({@link RequestGuardFilter}); esto cubre lo que Spring MVC decida por su cuenta.
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Error> methodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
        Set<HttpMethod> supported = ex.getSupportedHttpMethods();
        if (supported != null && !supported.isEmpty()) {
            response.allow(supported.toArray(HttpMethod[]::new));
        }
        return response.contentType(MediaType.APPLICATION_JSON).body(new Error(CodeEnum.INVALID_REQUEST));
    }

    /** Ruta que no se publica (005, FR-027), también si la pide el contenedor por su cuenta. */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    ResponseEntity<Error> notFound(Exception ex) {
        return error(HttpStatus.NOT_FOUND, CodeEnum.INVALID_REQUEST);
    }

    /** Formato de respuesta que no se ofrece (005, FR-027): sin cuerpo, no hay formato en el que darlo. */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<Void> notAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).build();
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

    /**
     * Error del cliente que lanza un subsistema por su cuenta (005, FR-030): una {@code ResponseStatusException}
     * 4xx, como la de Actuator ante una etiqueta de métrica mal formada, o el fallo de Tomcat al leer una
     * consulta mal codificada. Este consejo también se aplica al acceso de operación, que es otro contexto
     * web. Es un 4xx sin registro de error y sin el mensaje, que repetiría lo que envió el cliente. Una
     * excepción de estado 5xx sigue siendo un error propio.
     */
    @ExceptionHandler({ResponseStatusException.class, ErrorResponseException.class, InvalidParameterException.class})
    ResponseEntity<?> clientError(Exception ex) {
        if (ex instanceof ErrorResponse response) {
            HttpStatus status = HttpStatus.resolve(response.getStatusCode().value());
            return status != null && status.is4xxClientError() ? error(status, CodeEnum.INVALID_REQUEST)
                    : unexpected(ex);
        }
        return error(HttpStatus.BAD_REQUEST, CodeEnum.INVALID_REQUEST);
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

    /** El tipo se fija: con otro formato pedido, el cuerpo del contrato sale igual (005, FR-028). */
    static ResponseEntity<Error> error(HttpStatus status, CodeEnum code) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(new Error(code));
    }
}
