package ar.chiflete.weather.application.service;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.out.DailyForecastProvider;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.domain.CityCoordinates;
import ar.chiflete.weather.domain.DailyForecast;
import ar.chiflete.weather.domain.ObservedForecast;

/**
 * Caso de uso del pronóstico diario (004): una sola llamada al proveedor con las coordenadas de la
 * ciudad, nunca con la ubicación del usuario (FR-032). Registra cada petición con las
 * coordenadas, el resultado, el número de días, la duración y si se atendió con una respuesta guardada
 * (research R12, 005 FR-072). Un proveedor que no devuelve ningún día cuenta como fallo (FR-020,
 * research R10). Orden: validar → guardada → topes → proveedor → guardar (005, R3 y R5).
 *
 * <p>Un pronóstico guardado solo se sirve si su primer día sigue siendo la fecha local de la ciudad
 * (005, FR-066), y solo se guarda si la zona de la ciudad es legible y el primer día es hoy en ella: si
 * no, se entrega pero no se guarda. La fecha se calcula del instante del reloj y la zona de la ciudad.
 */
public class GetDailyForecastService implements GetDailyForecast {

    private static final Logger log = LoggerFactory.getLogger(GetDailyForecastService.class);

    private final DailyForecastProvider provider;
    private final Clock clock;
    private final ProviderGate gate;
    private final UsageMetrics metrics;
    private final RecentResponses<ObservedForecast> recent;

    public GetDailyForecastService(DailyForecastProvider provider, Clock clock, ProviderGate gate,
            UsageMetrics metrics, RecentResponses<ObservedForecast> recent) {
        this.provider = provider;
        this.clock = clock;
        this.gate = gate;
        this.metrics = metrics;
        this.recent = recent;
    }

    @Override
    public DailyForecast daily(double latitude, double longitude) {
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("coordinates out of range");
        }
        CityCoordinates city = new CityCoordinates(latitude, longitude);
        OperationLog operation = OperationLog.start(log, "DAILY_FORECAST", metrics)
                .with("latitude", latitude)
                .with("longitude", longitude);
        Optional<ObservedForecast> saved = recent.find(city).filter(forecast -> forecast.startsToday(clock.instant()));
        if (saved.isPresent()) {
            return answer(operation, saved.get(), ResponseSource.SAVED);
        }
        ObservedForecast observed = operation.run(() -> {
            ObservedForecast received =
                    gate.call(Provider.OPEN_METEO, () -> provider.daily(latitude, longitude));
            // Dentro de la llamada registrada, para que el log diga PROVIDER_ERROR.
            if (received.days().isEmpty()) {
                throw new ProviderUnavailableException();
            }
            return received;
        });
        if (observed.startsToday(clock.instant())) {
            recent.put(city, observed);
        }
        return answer(operation, observed, ResponseSource.PROVIDER);
    }

    private DailyForecast answer(OperationLog operation, ObservedForecast observed, ResponseSource source) {
        DailyForecast forecast = DailyForecast.from(observed.days());
        metrics.response(ResponseData.DAILY_FORECAST, source);
        operation.with("days", forecast.days().size()).with("saved", source == ResponseSource.SAVED)
                .finish("SUCCESS");
        return forecast;
    }
}
