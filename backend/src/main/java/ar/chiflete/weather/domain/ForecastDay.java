package ar.chiflete.weather.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

/**
 * Un día del pronóstico que entrega el sistema (004, data-model.md). Los datos ausentes quedan
 * vacíos y un cero informado no es ausente (FR-015). No conoce ni el reloj ni la zona horaria:
 * las fechas ya vienen locales de la ciudad (research R2).
 */
public record ForecastDay(
        LocalDate date,
        Optional<WeatherCondition> condition,
        Optional<Double> temperatureMax,
        Optional<Double> temperatureMin,
        Optional<Integer> precipitationProbability,
        Optional<Double> windSpeedMax,
        Optional<Integer> windDirection,
        Optional<Integer> uvIndex,
        Optional<LocalTime> sunrise,
        Optional<LocalTime> sunset) {

    public static ForecastDay from(DailyObservation observation) {
        return new ForecastDay(
                observation.date(),
                WeatherCondition.fromWmoCode(observation.weatherCode()),
                Optional.ofNullable(observation.temperatureMaxCelsius()),
                Optional.ofNullable(observation.temperatureMinCelsius()),
                Optional.ofNullable(observation.precipitationProbabilityPercent()),
                Optional.ofNullable(observation.windSpeedMaxKmh()),
                Optional.ofNullable(observation.windDirectionDegrees()),
                // Entero más cercano, las mitades hacia arriba (research R4, FR-012).
                Optional.ofNullable(observation.uvIndexMax()).map(uv -> (int) Math.floor(uv + 0.5)),
                sunEvent(observation.sunrise()),
                sunEvent(observation.sunset()));
    }

    /**
     * El proveedor marca con una medianoche el amanecer o el atardecer que no ocurre ese día
     * (noche polar o sol de medianoche, research R3): cualquier {@code 00:00} queda vacío.
     */
    private static Optional<LocalTime> sunEvent(LocalDateTime value) {
        return Optional.ofNullable(value)
                .map(LocalDateTime::toLocalTime)
                .filter(time -> !time.equals(LocalTime.MIDNIGHT));
    }
}
