package ar.chiflete.weather.domain;

import java.util.List;

/**
 * Pronóstico diario de una ciudad (004): de 1 a 7 días en el orden del proveedor, que es
 * cronológico y empieza por la fecha local de la ciudad (FR-001, FR-006).
 */
public record DailyForecast(MeasurementSystem measurementSystem, List<ForecastDay> days) {

    public static final int MAX_DAYS = 7;

    public DailyForecast {
        days = List.copyOf(days);
    }

    /**
     * @throws IllegalStateException si no hay ningún día; el caso de uso lo comprueba antes y lo
     *         trata como fallo del proveedor (research R10).
     */
    public static DailyForecast from(List<DailyObservation> observations) {
        if (observations.isEmpty()) {
            throw new IllegalStateException("no days");
        }
        return new DailyForecast(MeasurementSystem.METRIC,
                observations.stream().limit(MAX_DAYS).map(ForecastDay::from).toList());
    }
}
