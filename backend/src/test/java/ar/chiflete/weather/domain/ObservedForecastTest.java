package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** Cuándo el primer día del pronóstico sigue siendo la fecha local de la ciudad (005, FR-066). */
class ObservedForecastTest {

    private static final ZoneId HONOLULU = ZoneId.of("Pacific/Honolulu");
    private static final ZoneId AUCKLAND = ZoneId.of("Pacific/Auckland");

    private static ObservedForecast starting(String date, Optional<ZoneId> zone) {
        return new ObservedForecast(
                List.of(new DailyObservation(LocalDate.parse(date), null, null, null, null, null, null, null, null,
                        null)),
                zone);
    }

    @Test
    void itStartsTodayWhenTheFirstDayIsTheLocalDateOfTheCity() {
        ObservedForecast forecast = starting("2026-12-13", Optional.of(HONOLULU));

        // 09:59:59 UTC del 14 es el 13 a las 23:59:59 en Honolulu (UTC-10).
        assertThat(forecast.startsToday(Instant.parse("2026-12-14T09:59:59Z"))).isTrue();
        assertThat(forecast.startsToday(Instant.parse("2026-12-14T10:00:00Z"))).isFalse();
    }

    @Test
    void theDayChangeIsTheOneOfTheCityNotTheOneOfUtc() {
        ObservedForecast forecast = starting("2026-12-14", Optional.of(AUCKLAND));

        // Auckland está en UTC+13 en diciembre: el 14 empezó a las 11:00 UTC del 13.
        assertThat(forecast.startsToday(Instant.parse("2026-12-13T10:59:59Z"))).isFalse();
        assertThat(forecast.startsToday(Instant.parse("2026-12-13T11:00:00Z"))).isTrue();
        assertThat(forecast.startsToday(Instant.parse("2026-12-14T10:59:59Z"))).isTrue();
        assertThat(forecast.startsToday(Instant.parse("2026-12-14T11:00:00Z"))).isFalse();
    }

    @Test
    void withoutAReadableZoneItNeverStartsToday() {
        assertThat(starting("2026-12-13", Optional.empty()).startsToday(Instant.parse("2026-12-13T12:00:00Z")))
                .isFalse();
    }

    @Test
    void withoutDaysItNeverStartsToday() {
        assertThat(new ObservedForecast(List.of(), Optional.of(HONOLULU)).startsToday(Instant.parse("2026-12-13T12:00:00Z")))
                .isFalse();
    }
}
