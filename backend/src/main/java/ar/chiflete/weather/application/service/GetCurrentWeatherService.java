package ar.chiflete.weather.application.service;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.application.port.out.WeatherProvider;
import ar.chiflete.weather.domain.CityCoordinates;
import ar.chiflete.weather.domain.CurrentWeather;
import ar.chiflete.weather.domain.WeatherObservation;

/**
 * Caso de uso del clima actual: una sola llamada al proveedor con las coordenadas de la ciudad.
 * Registra cada petición con las coordenadas, el resultado, la duración y si se atendió con una
 * respuesta guardada (FR-028a, 005 FR-072). Orden: validar → guardada → topes → proveedor → guardar
 * (005, R3 y R5).
 *
 * <p>Se guarda la observación del proveedor, no el resultado: la marca de dato desactualizado se calcula
 * en cada petición (FR-067) y la hora mostrada es siempre la de la observación (FR-068). Una respuesta
 * guardada no llama al proveedor ni cuenta como consumo, y se sirve también si el proveedor está al
 * tope, en pausa o caído (FR-065).
 */
public class GetCurrentWeatherService implements GetCurrentWeather {

    private static final Logger log = LoggerFactory.getLogger(GetCurrentWeatherService.class);

    private final WeatherProvider provider;
    private final Clock clock;
    private final ProviderGate gate;
    private final UsageMetrics metrics;
    private final RecentResponses<WeatherObservation> recent;

    public GetCurrentWeatherService(WeatherProvider provider, Clock clock, ProviderGate gate, UsageMetrics metrics,
            RecentResponses<WeatherObservation> recent) {
        this.provider = provider;
        this.clock = clock;
        this.gate = gate;
        this.metrics = metrics;
        this.recent = recent;
    }

    @Override
    public CurrentWeather current(double latitude, double longitude) {
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("coordinates out of range");
        }
        CityCoordinates city = new CityCoordinates(latitude, longitude);
        OperationLog operation = OperationLog.start(log, "CURRENT_WEATHER", metrics)
                .with("latitude", latitude)
                .with("longitude", longitude);
        Optional<WeatherObservation> saved = recent.find(city);
        if (saved.isPresent()) {
            return answer(operation, saved.get(), ResponseSource.SAVED);
        }
        WeatherObservation observation = operation.run(
                () -> gate.call(Provider.OPEN_METEO, () -> provider.current(latitude, longitude)));
        recent.put(city, observation);
        return answer(operation, observation, ResponseSource.PROVIDER);
    }

    private CurrentWeather answer(OperationLog operation, WeatherObservation observation, ResponseSource source) {
        metrics.response(ResponseData.CURRENT_WEATHER, source);
        operation.with("saved", source == ResponseSource.SAVED).finish("SUCCESS");
        return CurrentWeather.from(observation, clock);
    }
}
