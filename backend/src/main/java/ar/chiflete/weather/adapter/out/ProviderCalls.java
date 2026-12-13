package ar.chiflete.weather.adapter.out;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;

/**
 * Traduce los fallos de una llamada a un proveedor (Open-Meteo o GeoNames) a excepciones de puerto: tiempo agotado de
 * conexión o de lectura → {@link ProviderTimeoutException}; cualquier otro error (4xx, 5xx, red,
 * respuesta ilegible) → {@link ProviderUnavailableException}.
 *
 * <p>Un proveedor que informa su cupo agotado con un estado HTTP de error (Open-Meteo, 429) pasa su
 * propia traducción de las respuestas de error: puede devolver
 * {@link ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException}. Ninguna
 * excepción lleva el mensaje, la URL ni el texto del proveedor.
 */
public final class ProviderCalls {

    private ProviderCalls() {
    }

    public static <T> T call(Supplier<T> request) {
        return call(request, response -> new ProviderUnavailableException());
    }

    /**
     * @param onErrorResponse traduce una respuesta de error del proveedor (4xx o 5xx) a la excepción de
     *                        puerto que corresponde; no debe copiar su mensaje ni su cuerpo
     */
    public static <T> T call(Supplier<T> request, Function<RestClientResponseException, RuntimeException> onErrorResponse) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw onErrorResponse.apply(e);
        } catch (RestClientException e) {
            if (isTimeout(e)) {
                throw new ProviderTimeoutException();
            }
            throw new ProviderUnavailableException();
        }
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException || t instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
