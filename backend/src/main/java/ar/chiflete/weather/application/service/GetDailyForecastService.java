package ar.chiflete.weather.application.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.out.DailyForecastProvider;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.DailyForecast;
import ar.chiflete.weather.domain.DailyObservation;

/**
 * Caso de uso del pronóstico diario (004): una sola llamada al proveedor con las coordenadas de la
 * ciudad, nunca con la ubicación del usuario (FR-032). Registra cada petición con las
 * coordenadas, el resultado, el número de días y la duración (research R12). Un proveedor que no
 * devuelve ningún día cuenta como fallo (FR-020, research R10).
 */
public class GetDailyForecastService implements GetDailyForecast {

    private static final Logger log = LoggerFactory.getLogger(GetDailyForecastService.class);

    private final DailyForecastProvider provider;

    public GetDailyForecastService(DailyForecastProvider provider) {
        this.provider = provider;
    }

    @Override
    public DailyForecast daily(double latitude, double longitude) {
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("coordinates out of range");
        }
        OperationLog operation = OperationLog.start(log, "DAILY_FORECAST")
                .with("latitude", latitude)
                .with("longitude", longitude);
        List<DailyObservation> days = operation.run(() -> {
            List<DailyObservation> received = provider.daily(latitude, longitude);
            // Dentro de la llamada registrada, para que el log diga PROVIDER_ERROR.
            if (received.isEmpty()) {
                throw new ProviderUnavailableException();
            }
            return received;
        });
        DailyForecast forecast = DailyForecast.from(days);
        operation.with("days", forecast.days().size()).finish("SUCCESS");
        return forecast;
    }
}
