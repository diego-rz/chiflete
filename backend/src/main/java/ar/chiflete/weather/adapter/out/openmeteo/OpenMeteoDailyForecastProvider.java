package ar.chiflete.weather.adapter.out.openmeteo;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import ar.chiflete.weather.adapter.out.ProviderCalls;
import ar.chiflete.weather.application.port.out.DailyForecastProvider;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.DailyForecast;
import ar.chiflete.weather.domain.DailyObservation;
import ar.chiflete.weather.domain.ObservedForecast;

/**
 * Pronóstico diario con la Forecast API de Open-Meteo (004, research R1). Es una consulta propia,
 * distinta de la del clima actual, para que cada una falle por separado (FR-019). Con
 * {@code timezone=auto} el proveedor entrega las fechas y el amanecer y el atardecer en hora local
 * de la ciudad, en ISO 8601 sin desplazamiento (research R2). Las unidades por defecto ya son
 * métricas.
 *
 * <p>Cada array de {@code daily} puede faltar, ser más corto que {@code time} o contener
 * {@code null}: en esos casos el dato de ese día queda ausente (research R10). Un amanecer o
 * atardecer ilegible también queda ausente; una fecha de {@code time} ilegible invalida la respuesta
 * ({@link ProviderUnavailableException}). El número de días lo marca {@code time}, como mucho 7.
 *
 * <p>Entrega también la zona horaria de la ciudad ({@code timezone}), que permite saber cuándo cambia
 * su día (005, FR-066). Si falta o no se entiende, queda vacía y el resto de la respuesta sigue siendo
 * válido.
 */
public class OpenMeteoDailyForecastProvider implements DailyForecastProvider {

    static final String DAILY_URI = "/v1/forecast?latitude={latitude}&longitude={longitude}"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
            + "wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset"
            + "&timezone=auto&forecast_days=7";

    private final RestClient client;

    public OpenMeteoDailyForecastProvider(RestClient client) {
        this.client = client;
    }

    @Override
    public ObservedForecast daily(double latitude, double longitude) {
        DailyResponse response = ProviderCalls.call(() -> client.get()
                .uri(DAILY_URI, latitude, longitude)
                .retrieve()
                .body(DailyResponse.class), OpenMeteoQuota::translate);
        if (response == null || response.daily() == null || response.daily().time() == null) {
            return new ObservedForecast(List.of(), Optional.empty());
        }
        Daily d = response.daily();
        int count = Math.min(d.time().size(), DailyForecast.MAX_DAYS);
        List<DailyObservation> days = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            days.add(new DailyObservation(
                    date(at(d.time(), i)),
                    at(d.weatherCode(), i),
                    at(d.temperatureMax(), i),
                    at(d.temperatureMin(), i),
                    at(d.precipitationProbabilityMax(), i),
                    at(d.windSpeedMax(), i),
                    at(d.windDirectionDominant(), i),
                    at(d.uvIndexMax(), i),
                    dateTime(at(d.sunrise(), i)),
                    dateTime(at(d.sunset(), i))));
        }
        return new ObservedForecast(days, zone(response.timezone()));
    }

    /** Una zona que falta o no existe es un dato ausente: el pronóstico se entrega, pero no se guarda. */
    private static Optional<ZoneId> zone(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ZoneId.of(value));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    /** El valor del día {@code i}, o {@code null} si el array falta o es más corto. */
    private static <T> T at(List<T> values, int i) {
        return values != null && i < values.size() ? values.get(i) : null;
    }

    /** Un día sin fecha legible no se puede ubicar en el calendario: la respuesta no es válida. */
    private static LocalDate date(String value) {
        if (value == null) {
            throw new ProviderUnavailableException();
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new ProviderUnavailableException();
        }
    }

    /**
     * Un amanecer o atardecer ilegible es un dato ausente de ese día, como un {@code null}: no
     * invalida el resto del pronóstico (FR-015).
     */
    private static LocalDateTime dateTime(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record DailyResponse(String timezone, Daily daily) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Daily(
            List<String> time,
            @JsonProperty("weather_code") List<Integer> weatherCode,
            @JsonProperty("temperature_2m_max") List<Double> temperatureMax,
            @JsonProperty("temperature_2m_min") List<Double> temperatureMin,
            @JsonProperty("precipitation_probability_max") List<Integer> precipitationProbabilityMax,
            @JsonProperty("wind_speed_10m_max") List<Double> windSpeedMax,
            @JsonProperty("wind_direction_10m_dominant") List<Integer> windDirectionDominant,
            @JsonProperty("uv_index_max") List<Double> uvIndexMax,
            List<String> sunrise,
            List<String> sunset) {
    }
}
