package ar.chiflete.weather.adapter.out.openmeteo;

import java.util.Locale;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;

/**
 * Cómo informa Open-Meteo que su cupo está agotado (005, research R2): HTTP 429 con
 * {@code {"error":true,"reason":"..."}}. La cabecera {@code X-RateLimit-Window} dice qué ventana
 * superó (60, 3600 u 86400 segundos); si falta, se lee el comienzo del motivo.
 *
 * <ul>
 *   <li>Ventana de 60 s, o "Minutely…": cupo por minuto ({@code perMinute}).
 *   <li>Cualquier otra ventana ("Hourly…", "Daily…") u otro 429: cupo agotado, pausa de 15 minutos.
 *   <li>"Too many concurrent requests", sin ventana: no es cupo agotado sino un fallo del proveedor.
 * </ul>
 *
 * <p>El motivo solo se compara con esos comienzos: no se copia, no se registra ni se devuelve.
 */
final class OpenMeteoQuota {

    static final String WINDOW_HEADER = "X-RateLimit-Window";

    /** El estado con el que Open-Meteo informa el cupo agotado. */
    static final int TOO_MANY_REQUESTS = HttpStatus.TOO_MANY_REQUESTS.value();

    private static final String MINUTE_WINDOW = "60";
    private static final String MINUTELY = "minutely";
    private static final String CONCURRENT = "too many concurrent";

    private OpenMeteoQuota() {
    }

    /** Traducción de una respuesta de error recibida con {@code retrieve()}. */
    static RuntimeException translate(RestClientResponseException error) {
        if (error.getStatusCode().value() != TOO_MANY_REQUESTS) {
            return new ProviderUnavailableException();
        }
        return notice(error.getResponseHeaders(), reasonOf(error));
    }

    /**
     * La excepción que corresponde a un 429, con las cabeceras de la respuesta y su motivo, que puede
     * faltar.
     */
    static RuntimeException notice(HttpHeaders headers, String reason) {
        String window = headers == null ? null : headers.getFirst(WINDOW_HEADER);
        if (window != null) {
            return new ProviderQuotaExhaustedException(MINUTE_WINDOW.equals(window.strip()));
        }
        String lowerReason = reason == null ? "" : reason.strip().toLowerCase(Locale.ROOT);
        if (lowerReason.startsWith(CONCURRENT)) {
            return new ProviderUnavailableException();
        }
        return new ProviderQuotaExhaustedException(lowerReason.startsWith(MINUTELY));
    }

    private static String reasonOf(RestClientResponseException error) {
        try {
            OpenMeteoCityCatalog.ErrorResponse body = error.getResponseBodyAs(OpenMeteoCityCatalog.ErrorResponse.class);
            return body == null ? null : body.reason();
        } catch (RuntimeException unreadable) {
            // Un cuerpo ilegible es "cualquier otro 429": solo falta el motivo.
            return null;
        }
    }
}
