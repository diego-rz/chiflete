package ar.chiflete.weather.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un día del pronóstico tal como lo entrega el proveedor (004, research R1). Todo campo salvo
 * {@code date} puede ser {@code null}. Las fechas y horas son locales de la ciudad
 * ({@code timezone=auto}), sin desplazamiento. {@code weatherCode} es el código WMO crudo y
 * {@code uvIndexMax}, el índice sin redondear.
 */
public record DailyObservation(
        LocalDate date,
        Integer weatherCode,
        Double temperatureMaxCelsius,
        Double temperatureMinCelsius,
        Integer precipitationProbabilityPercent,
        Double windSpeedMaxKmh,
        Integer windDirectionDegrees,
        Double uvIndexMax,
        LocalDateTime sunrise,
        LocalDateTime sunset) {
}
