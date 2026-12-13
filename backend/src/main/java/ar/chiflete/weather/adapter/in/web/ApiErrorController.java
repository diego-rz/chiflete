package ar.chiflete.weather.adapter.in.web;

import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import ar.chiflete.weather.adapter.in.web.model.Error;
import ar.chiflete.weather.adapter.in.web.model.Error.CodeEnum;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Respuesta de los errores que el contenedor resuelve sin pasar por Spring MVC (005, FR-027, FR-028,
 * research R9), en lugar de la página de error por omisión: el mismo cuerpo del contrato, sin la ruta,
 * la fecha ni el mensaje del contenedor.
 *
 * <p>Un error del cliente (4xx) lleva {@code INVALID_REQUEST}; uno propio (5xx) no lleva cuerpo. No se
 * publica como ruta: el filtro de entrada ({@link RequestGuardFilter}) responde 404 a {@code /error}, y
 * solo el contenedor llega aquí, al redirigir un error.
 */
@Controller
class ApiErrorController implements ErrorController {

    @RequestMapping("${spring.web.error.path:/error}")
    ResponseEntity<Error> error(HttpServletRequest request) {
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = attribute instanceof Integer code ? HttpStatus.resolve(code) : null;
        if (status == null || !status.is4xxClientError()) {
            return ResponseEntity.status(status != null && status.is5xxServerError()
                    ? status : HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(new Error(CodeEnum.INVALID_REQUEST));
    }
}
