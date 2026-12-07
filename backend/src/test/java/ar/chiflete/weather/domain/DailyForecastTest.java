package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class DailyForecastTest {

    private static final LocalDate FIRST = LocalDate.parse("2026-12-04");

    private static List<DailyObservation> days(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> new DailyObservation(FIRST.plusDays(i), 3, 24.0, 14.0, 10, 15.0, 30, 8.0, null, null))
                .toList();
    }

    @Test
    void keepsTheOrderOfTheProvider() {
        DailyForecast forecast = DailyForecast.from(days(7));

        assertThat(forecast.days()).extracting(ForecastDay::date)
                .containsExactly(FIRST, FIRST.plusDays(1), FIRST.plusDays(2), FIRST.plusDays(3),
                        FIRST.plusDays(4), FIRST.plusDays(5), FIRST.plusDays(6));
    }

    @Test
    void keepsAtMostTheFirstSevenDays() {
        DailyForecast forecast = DailyForecast.from(days(9));

        assertThat(forecast.days()).hasSize(7);
        assertThat(forecast.days().getLast().date()).isEqualTo(FIRST.plusDays(6));
    }

    @Test
    void keepsFewerDaysThanSeven() {
        assertThat(DailyForecast.from(days(3)).days()).hasSize(3);
    }

    @Test
    void isAlwaysMetric() {
        assertThat(DailyForecast.from(days(1)).measurementSystem()).isEqualTo(MeasurementSystem.METRIC);
    }

    @Test
    void anEmptyListIsNotAForecast() {
        assertThatThrownBy(() -> DailyForecast.from(List.of())).isInstanceOf(IllegalStateException.class);
    }
}
