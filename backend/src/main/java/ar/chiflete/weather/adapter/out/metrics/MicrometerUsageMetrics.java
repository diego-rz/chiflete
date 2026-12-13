package ar.chiflete.weather.adapter.out.metrics;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * {@link UsageMetrics} con Micrometer (005, FR-055). {@code chiflete.requests.busy} cuenta las
 * peticiones rechazadas por saturación, con las etiquetas {@code provider} ({@code open_meteo},
 * {@code geonames}) y {@code reason} ({@code limit_reached}, {@code quota_exhausted}), y nada más:
 * ni coordenadas, ni texto, ni direcciones. Las cuatro combinaciones existen desde el arranque, con 0.
 *
 * <p>{@code chiflete.responses} cuenta las peticiones de clima y pronóstico atendidas con éxito, con las
 * etiquetas {@code data} ({@code current_weather}, {@code daily_forecast}) y {@code source}
 * ({@code saved}, {@code provider}), y nada más: ni coordenadas ni nombres de ciudad (005, FR-073).
 * También existen desde el arranque, con 0.
 */
public class MicrometerUsageMetrics implements UsageMetrics {

    static final String BUSY = "chiflete.requests.busy";
    static final String RESPONSES = "chiflete.responses";

    private final Map<Provider, Map<BusyReason, Counter>> busy = new EnumMap<>(Provider.class);
    private final Map<ResponseData, Map<ResponseSource, Counter>> responses = new EnumMap<>(ResponseData.class);

    public MicrometerUsageMetrics(MeterRegistry registry) {
        for (Provider provider : Provider.values()) {
            Map<BusyReason, Counter> byReason = new EnumMap<>(BusyReason.class);
            for (BusyReason reason : BusyReason.values()) {
                byReason.put(reason, Counter.builder(BUSY)
                        .description("Peticiones válidas rechazadas por saturación de un proveedor")
                        .tag("provider", tag(provider))
                        .tag("reason", tag(reason))
                        .register(registry));
            }
            busy.put(provider, byReason);
        }
        for (ResponseData data : ResponseData.values()) {
            Map<ResponseSource, Counter> bySource = new EnumMap<>(ResponseSource.class);
            for (ResponseSource source : ResponseSource.values()) {
                bySource.put(source, Counter.builder(RESPONSES)
                        .description("Peticiones de clima y pronóstico atendidas con éxito, por origen")
                        .tag("data", tag(data))
                        .tag("source", tag(source))
                        .register(registry));
            }
            responses.put(data, bySource);
        }
    }

    @Override
    public void busy(Provider provider, BusyReason reason) {
        busy.get(provider).get(reason).increment();
    }

    @Override
    public void response(ResponseData data, ResponseSource source) {
        responses.get(data).get(source).increment();
    }

    private static String tag(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
