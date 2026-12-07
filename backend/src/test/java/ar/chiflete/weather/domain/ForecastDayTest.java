package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;

class ForecastDayTest {

    private static final LocalDate DATE = LocalDate.parse("2026-12-04");

    private static DailyObservation withCode(Integer weatherCode) {
        return new DailyObservation(DATE, weatherCode, 24.3, 14.8, 0, 16.6, 30, 8.9,
                LocalDateTime.parse("2026-12-04T06:04"), LocalDateTime.parse("2026-12-04T20:09"));
    }

    private static DailyObservation withUv(Double uvIndexMax) {
        return new DailyObservation(DATE, 3, 24.3, 14.8, 0, 16.6, 30, uvIndexMax, null, null);
    }

    private static DailyObservation withSun(LocalDateTime sunrise, LocalDateTime sunset) {
        return new DailyObservation(DATE, 3, 24.3, 14.8, 0, 16.6, 30, 8.9, sunrise, sunset);
    }

    @Test
    void classifiesTheDailyWmoCodeLikeTheCurrentWeather() {
        assertThat(ForecastDay.from(withCode(3)).condition()).contains(WeatherCondition.CLOUDY);
        assertThat(ForecastDay.from(withCode(null)).condition()).isEmpty();
        assertThat(ForecastDay.from(withCode(4)).condition()).isEmpty();
    }

    @Test
    void roundsTheUvIndexToTheNearestIntegerWithHalvesUp() {
        assertThat(ForecastDay.from(withUv(2.49)).uvIndex()).contains(2);
        assertThat(ForecastDay.from(withUv(2.5)).uvIndex()).contains(3);
        assertThat(ForecastDay.from(withUv(5.5)).uvIndex()).contains(6);
        assertThat(ForecastDay.from(withUv(7.5)).uvIndex()).contains(8);
        assertThat(ForecastDay.from(withUv(10.5)).uvIndex()).contains(11);
        assertThat(ForecastDay.from(withUv(0.0)).uvIndex()).contains(0);
        assertThat(ForecastDay.from(withUv(null)).uvIndex()).isEmpty();
    }

    @Test
    void keepsTheLocalTimeOfSunriseAndSunset() {
        ForecastDay day = ForecastDay.from(withSun(LocalDateTime.parse("2026-12-04T06:04"),
                LocalDateTime.parse("2026-12-04T20:09")));

        assertThat(day.sunrise()).contains(LocalTime.of(6, 4));
        assertThat(day.sunset()).contains(LocalTime.of(20, 9));
    }

    @Test
    void midnightMeansTheSunDoesNotRiseOrSet() {
        // Noche polar: los dos a la medianoche del mismo día (research R3).
        ForecastDay polarNight = ForecastDay.from(withSun(LocalDateTime.parse("2026-12-04T00:00"),
                LocalDateTime.parse("2026-12-04T00:00")));
        // Sol de medianoche: el atardecer a la medianoche del día siguiente.
        ForecastDay midnightSun = ForecastDay.from(withSun(LocalDateTime.parse("2026-12-04T00:00"),
                LocalDateTime.parse("2026-12-05T00:00")));

        assertThat(polarNight.sunrise()).isEmpty();
        assertThat(polarNight.sunset()).isEmpty();
        assertThat(midnightSun.sunrise()).isEmpty();
        assertThat(midnightSun.sunset()).isEmpty();
    }

    @Test
    void missingSunriseAndSunsetStayEmpty() {
        ForecastDay day = ForecastDay.from(withSun(null, null));

        assertThat(day.sunrise()).isEmpty();
        assertThat(day.sunset()).isEmpty();
    }

    @Test
    void zeroIsNotMissing() {
        DailyObservation observation = new DailyObservation(DATE, 0, 0.0, 0.0, 0, 0.0, 0, 0.0, null, null);

        ForecastDay day = ForecastDay.from(observation);

        assertThat(day.precipitationProbability()).contains(0);
        assertThat(day.windSpeedMax()).contains(0.0);
        assertThat(day.temperatureMax()).contains(0.0);
        assertThat(day.temperatureMin()).contains(0.0);
        assertThat(day.windDirection()).contains(0);
    }

    @Test
    void copiesTemperaturesAndWindUnchanged() {
        ForecastDay day = ForecastDay.from(withCode(3));

        assertThat(day.date()).isEqualTo(DATE);
        assertThat(day.temperatureMax()).contains(24.3);
        assertThat(day.temperatureMin()).contains(14.8);
        assertThat(day.precipitationProbability()).contains(0);
        assertThat(day.windSpeedMax()).contains(16.6);
        assertThat(day.windDirection()).contains(30);
    }

    @Test
    void missingValuesStayEmpty() {
        DailyObservation observation = new DailyObservation(DATE, null, null, null, null, null, null, null, null, null);

        ForecastDay day = ForecastDay.from(observation);

        assertThat(day.condition()).isEmpty();
        assertThat(day.temperatureMax()).isEmpty();
        assertThat(day.temperatureMin()).isEmpty();
        assertThat(day.precipitationProbability()).isEmpty();
        assertThat(day.windSpeedMax()).isEmpty();
        assertThat(day.windDirection()).isEmpty();
        assertThat(day.uvIndex()).isEmpty();
    }
}
