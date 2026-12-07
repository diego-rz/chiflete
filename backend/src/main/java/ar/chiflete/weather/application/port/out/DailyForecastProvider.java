package ar.chiflete.weather.application.port.out;

import java.util.List;

import ar.chiflete.weather.domain.DailyObservation;

/**
 * Proveedor del pronóstico diario (004). Devuelve los días en orden cronológico, en el calendario
 * local de las coordenadas consultadas, o una lista vacía si no informa ninguno. Lanza
 * {@link ProviderUnavailableException} o {@link ProviderTimeoutException} si falla.
 */
public interface DailyForecastProvider {

    List<DailyObservation> daily(double latitude, double longitude);
}
