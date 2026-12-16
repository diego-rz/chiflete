package ar.chiflete.weather.application.port.out;

import ar.chiflete.weather.domain.ObservedForecast;

/**
 * Proveedor del pronóstico diario (004). Devuelve los días en orden cronológico, en el calendario
 * local de las coordenadas consultadas, junto con la zona horaria de la ciudad (005, FR-066), o ningún
 * día si no informa ninguno. La zona está vacía si el proveedor no la informa o no se entiende: el
 * pronóstico se entrega igual. Lanza {@link ProviderUnavailableException} o
 * {@link ProviderTimeoutException} si falla.
 */
public interface DailyForecastProvider {

    ObservedForecast daily(double latitude, double longitude);
}
