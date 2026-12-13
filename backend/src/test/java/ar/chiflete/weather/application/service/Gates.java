package ar.chiflete.weather.application.service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.application.service.ProviderLimits.Limit;

/** Apoyos de las pruebas de los casos de uso: un {@link ProviderGate} con topes a medida y métricas que se anotan. */
public final class Gates {

    private static final int HUGE = 1_000_000;

    private Gates() {
    }

    /** Topes que ninguna prueba unitaria alcanza. */
    public static ProviderGate unlimited(Clock clock) {
        return limited(clock, HUGE, HUGE);
    }

    /** Open-Meteo con {@code openMeteoPerMinute} por minuto y GeoNames con {@code geoNamesCreditsPerHour} créditos por hora. */
    public static ProviderGate limited(Clock clock, int openMeteoPerMinute, int geoNamesCreditsPerHour) {
        return new ProviderGate(Map.of(
                Provider.OPEN_METEO, new ProviderLimits(List.of(new Limit(Duration.ofMinutes(1), openMeteoPerMinute))),
                Provider.GEONAMES, new ProviderLimits(List.of(new Limit(Duration.ofHours(1), geoNamesCreditsPerHour)))),
                clock);
    }

    /** Anota los rechazos por saturación y las respuestas atendidas que se le informan. */
    public static final class RecordingMetrics implements UsageMetrics {

        public record Busy(Provider provider, BusyReason reason) {
        }

        public record Response(ResponseData data, ResponseSource source) {
        }

        public final List<Busy> busy = new ArrayList<>();
        public final List<Response> responses = new ArrayList<>();

        @Override
        public void busy(Provider provider, BusyReason reason) {
            busy.add(new Busy(provider, reason));
        }

        @Override
        public void response(ResponseData data, ResponseSource source) {
            responses.add(new Response(data, source));
        }
    }
}
