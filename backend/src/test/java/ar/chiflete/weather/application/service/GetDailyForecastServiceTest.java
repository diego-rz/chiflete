package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ar.chiflete.weather.application.port.out.DailyForecastProvider;
import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.service.Gates.RecordingMetrics;
import ar.chiflete.weather.domain.DailyForecast;
import ar.chiflete.weather.domain.DailyObservation;
import ar.chiflete.weather.domain.ObservedForecast;
import ar.chiflete.weather.support.MutableClock;

class GetDailyForecastServiceTest {

    private static final LocalDate FIRST = LocalDate.parse("2026-12-04");

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T12:00:00Z"));
    private final RecordingMetrics metrics = new RecordingMetrics();
    private final FakeProvider provider = new FakeProvider();
    private final GetDailyForecastService service =
            new GetDailyForecastService(provider, clock, Gates.limited(clock, 2, 1_000_000), metrics,
                    new RecentResponses<>(clock));
    private final LogCapture logs = new LogCapture(GetDailyForecastService.class);

    @AfterEach
    void detach() {
        logs.close();
    }

    @Test
    void asksTheProviderOnceWithTheCityCoordinatesAndBuildsTheForecast() {
        DailyForecast forecast = service.daily(-31.4135, -64.18105);

        assertThat(provider.requests).containsExactly("-31.4135|-64.18105");
        assertThat(forecast.days()).hasSize(7);
        assertThat(forecast.days().getFirst().date()).isEqualTo(FIRST);
        assertThat(forecast.days().getFirst().uvIndex()).contains(9);
    }

    @Test
    void logsSuccessWithCoordinatesDaysAndDuration() {
        service.daily(-31.4135, -64.18105);

        assertThat(logs.events()).hasSize(1);
        Map<String, Object> entry = LogCapture.keyValues(logs.events().getFirst());
        assertThat(entry).containsEntry("operation", "DAILY_FORECAST")
                .containsEntry("outcome", "SUCCESS")
                .containsEntry("latitude", -31.4135)
                .containsEntry("longitude", -64.18105)
                .containsEntry("days", 7)
                .containsKey("durationMs");
    }

    @Test
    void rejectsCoordinatesOutOfRangeWithoutCallingTheProvider() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(91, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(0, 181));
        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(-91, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(0, -181));
        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(Double.NaN, 0));
        assertThat(provider.requests).isEmpty();
        assertThat(logs.events()).isEmpty();
    }

    @Test
    void noDaysIsAProviderFailure() {
        provider.days = Optional.of(List.of());

        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105))
                .isExactlyInstanceOf(ProviderUnavailableException.class);

        assertThat(logs.events()).hasSize(1);
        assertThat(LogCapture.keyValues(logs.events().getFirst()))
                .containsEntry("operation", "DAILY_FORECAST")
                .containsEntry("outcome", "PROVIDER_ERROR")
                .containsEntry("latitude", -31.4135)
                .doesNotContainKey("days")
                .containsKey("durationMs");
    }

    @Test
    void providerFailuresAreLoggedAndPropagated() {
        provider.failure = new ProviderUnavailableException();
        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105)).isInstanceOf(ProviderUnavailableException.class);

        provider.failure = new ProviderTimeoutException();
        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105)).isInstanceOf(ProviderTimeoutException.class);

        assertThat(LogCapture.keyValues(logs.events().get(0)))
                .containsEntry("operation", "DAILY_FORECAST").containsEntry("outcome", "PROVIDER_ERROR");
        assertThat(LogCapture.keyValues(logs.events().get(1)))
                .containsEntry("operation", "DAILY_FORECAST").containsEntry("outcome", "TIMEOUT")
                .containsEntry("longitude", -64.18105).containsKey("durationMs");
    }

    // ---- Topes y pausa (005, FR-001, FR-005, FR-009, FR-054, FR-055) ----

    @Test
    void withTheLimitReachedItDoesNotCallTheProviderAndLogsTheBusyOutcomeWithCoordinates() {
        service.daily(-31.4135, -64.18105);
        service.daily(-31.4135, -64.18105);
        logs.events().clear();

        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105)).isInstanceOfSatisfying(
                ProviderBusyException.class, busy -> {
                    assertThat(busy.provider()).isEqualTo(Provider.OPEN_METEO);
                    assertThat(busy.reason()).isEqualTo(BusyReason.LIMIT_REACHED);
                });

        assertThat(provider.requests).hasSize(2);
        assertThat(logs.events()).hasSize(1);
        assertThat(LogCapture.keyValues(logs.events().getFirst()))
                .containsEntry("operation", "DAILY_FORECAST")
                .containsEntry("outcome", "SERVICE_BUSY")
                .containsEntry("provider", "OPEN_METEO")
                .containsEntry("reason", "LIMIT_REACHED")
                .containsEntry("latitude", -31.4135)
                .doesNotContainKey("days")
                .containsKey("durationMs");
        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.OPEN_METEO, BusyReason.LIMIT_REACHED));
    }

    @Test
    void aQuotaNoticeAnswersBusyAndPausesTheProvider() {
        provider.failure = new ProviderQuotaExhaustedException(false);

        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105)).isInstanceOf(ProviderBusyException.class);
        assertThatThrownBy(() -> service.daily(-31.4135, -64.18105)).isInstanceOf(ProviderBusyException.class);

        assertThat(provider.requests).hasSize(1);
        assertThat(metrics.busy).hasSize(2).allMatch(busy -> busy.reason() == BusyReason.QUOTA_EXHAUSTED);
    }

    @Test
    void anInvalidRequestIsRejectedBeforeTheLimitsAndConsumesNothing() {
        service.daily(-31.4135, -64.18105);
        service.daily(-31.4135, -64.18105);

        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(0, 181));

        assertThat(metrics.busy).isEmpty();
    }


    // ---- Respuestas guardadas (005, US8) ----

    private static final double LAT = -31.4135;
    private static final double LON = -64.18105;
    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");
    private static final ZoneId AUCKLAND = ZoneId.of("Pacific/Auckland");

    /** El proveedor entrega un pronóstico que empieza hoy en la zona de la ciudad, así que puede guardarse. */
    private void providerStartsToday(ZoneId zone) {
        provider.zone = Optional.of(zone);
        provider.firstDay = clock.instant().atZone(zone).toLocalDate();
    }

    private List<Map<String, Object>> successLines() {
        return logs.events().stream().map(LogCapture::keyValues)
                .filter(entry -> "SUCCESS".equals(entry.get("outcome"))).toList();
    }

    @Test
    void aRepeatedCityIsServedFromWhatIsSavedWithoutCallingTheProvider() {
        providerStartsToday(CORDOBA);

        DailyForecast first = service.daily(LAT, LON);
        clock.advance(Duration.ofMinutes(2));
        DailyForecast second = service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-013) una sola llamada").hasSize(1);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void theSavedForecastExpiresFiveMinutesAfterTheProviderAnswered() {
        providerStartsToday(CORDOBA);
        service.daily(LAT, LON);
        clock.advance(Duration.ofMinutes(5).minusMillis(1));
        service.daily(LAT, LON);
        assertThat(provider.requests).as("(005, FR-061) a los 4 min 59,999 s").hasSize(1);

        clock.advance(Duration.ofMillis(1));
        service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-061) a los 5 min exactos se vuelve a pedir").hasSize(2);
    }

    @Test
    void theLogSaysWhetherTheResponseWasSavedWithTheSameKeysInBothCases() {
        providerStartsToday(CORDOBA);
        service.daily(LAT, LON);
        service.daily(LAT, LON);

        List<Map<String, Object>> lines = successLines();
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("saved", false);
        assertThat(lines.get(1)).containsEntry("saved", true).containsEntry("operation", "DAILY_FORECAST")
                .containsEntry("days", 7);
        assertThat(lines.get(1).keySet()).as("(005, FR-072) sin ningún otro dato")
                .containsExactlyInAnyOrderElementsOf(lines.get(0).keySet());
    }

    @Test
    void successfulResponsesAreCountedBySourceAndFailuresAreNot() {
        providerStartsToday(CORDOBA);
        service.daily(LAT, LON);
        service.daily(LAT, LON);
        provider.failure = new ProviderUnavailableException();
        assertThatThrownBy(() -> service.daily(-1.5, -1.5)).isInstanceOf(ProviderUnavailableException.class);

        assertThat(metrics.responses).as("(005, FR-073)").containsExactly(
                new RecordingMetrics.Response(ResponseData.DAILY_FORECAST, ResponseSource.PROVIDER),
                new RecordingMetrics.Response(ResponseData.DAILY_FORECAST, ResponseSource.SAVED));
    }

    @Test
    void withoutAReadableZoneItIsDeliveredButNotSaved() {
        provider.zone = Optional.empty();

        service.daily(LAT, LON);
        DailyForecast second = service.daily(LAT, LON);

        assertThat(second.days()).hasSize(7);
        assertThat(provider.requests).as("(005, FR-066) cada consulta llama al proveedor").hasSize(2);
        assertThat(successLines()).extracting(line -> line.get("saved")).containsExactly(false, false);
        assertThat(metrics.responses).extracting(RecordingMetrics.Response::source)
                .containsExactly(ResponseSource.PROVIDER, ResponseSource.PROVIDER);
    }

    @Test
    void ifTheFirstDayIsNotTodayInTheCityItIsDeliveredButNotSaved() {
        provider.zone = Optional.of(CORDOBA);
        provider.firstDay = clock.instant().atZone(CORDOBA).toLocalDate().minusDays(1);

        service.daily(LAT, LON);
        service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-066)").hasSize(2);
    }

    @Test
    void anEmptyForecastIsAFailureAndIsNotSaved() {
        providerStartsToday(CORDOBA);
        provider.days = Optional.of(List.of());
        assertThatThrownBy(() -> service.daily(LAT, LON)).isExactlyInstanceOf(ProviderUnavailableException.class);
        // Un minuto entre llamadas: los fallos también consumen del tope de 2 por minuto.
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> service.daily(LAT, LON)).isExactlyInstanceOf(ProviderUnavailableException.class);
        clock.advance(Duration.ofMinutes(1));
        provider.days = Optional.empty();

        service.daily(LAT, LON);
        service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-063) dos fallos y una respuesta correcta").hasSize(3);
    }

    @Test
    void aFailureIsNotSavedSoTheProviderIsCalledAgain() {
        providerStartsToday(CORDOBA);
        provider.failure = new ProviderTimeoutException();
        assertThatThrownBy(() -> service.daily(LAT, LON)).isInstanceOf(ProviderTimeoutException.class);
        provider.failure = null;

        service.daily(LAT, LON);
        service.daily(LAT, LON);

        assertThat(provider.requests).hasSize(2);
    }

    @Test
    void aSavedForecastIsNotServedOnceTheDayChangesInTheCityEvenBeforeFiveMinutes() {
        // Auckland: UTC+13 en diciembre. A las 10:58 UTC son las 23:58 del día 13 allí.
        clock.set(Instant.parse("2026-12-13T10:58:00Z"));
        providerStartsToday(AUCKLAND);
        DailyForecast first = service.daily(LAT, LON);
        assertThat(first.days().getFirst().date()).isEqualTo(LocalDate.parse("2026-12-13"));

        clock.advance(Duration.ofSeconds(119));
        service.daily(LAT, LON);
        assertThat(provider.requests).as("(005, FR-066) un segundo antes de la medianoche local").hasSize(1);

        clock.advance(Duration.ofSeconds(1));
        providerStartsToday(AUCKLAND);
        DailyForecast next = service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-066) a la medianoche local se vuelve a pedir").hasSize(2);
        assertThat(next.days().getFirst().date()).isEqualTo(LocalDate.parse("2026-12-14"));
    }

    @Test
    void theDayChangeInUtcAloneDoesNotInvalidateTheSavedForecast() {
        // 23:58 UTC: en Córdoba (UTC-3) son las 20:58 del mismo día.
        clock.set(Instant.parse("2026-12-13T23:58:00Z"));
        providerStartsToday(CORDOBA);
        service.daily(LAT, LON);

        clock.advance(Duration.ofMinutes(3));
        service.daily(LAT, LON);

        assertThat(provider.requests).as("(005, FR-066) es el mismo día en la ciudad").hasSize(1);
    }

    @Test
    void aSavedForecastIsServedWithTheLimitReachedWhilePausedAndWhenTheProviderIsDown() {
        providerStartsToday(CORDOBA);
        service.daily(LAT, LON);
        service.daily(-2.5, -2.5);
        assertThatThrownBy(() -> service.daily(-3.5, -3.5)).isInstanceOf(ProviderBusyException.class);
        for (int i = 0; i < 20; i++) {
            service.daily(LAT, LON);
        }
        assertThat(provider.requests).as("(005, FR-065) con el tope alcanzado").hasSize(2);

        clock.advance(Duration.ofMinutes(1));
        provider.failure = new ProviderQuotaExhaustedException(false);
        assertThatThrownBy(() -> service.daily(-4.5, -4.5)).isInstanceOf(ProviderBusyException.class);
        service.daily(LAT, LON);
        provider.failure = new ProviderUnavailableException();
        service.daily(LAT, LON);

        assertThat(metrics.busy).as("servir lo guardado no es una saturación").hasSize(2);
    }

    @Test
    void anInvalidRequestIsRejectedBeforeLookingAtWhatIsSaved() {
        providerStartsToday(CORDOBA);
        service.daily(0, 0);

        assertThatIllegalArgumentException().isThrownBy(() -> service.daily(0, 181));

        assertThat(provider.requests).hasSize(1);
        assertThat(successLines()).hasSize(1);
    }

    @Test
    void theKeyIsTheNumericValueOfTheCoordinates() {
        providerStartsToday(CORDOBA);

        service.daily(-0.0, 10);
        service.daily(0.0, 10);
        service.daily(0.0, 10.0);

        assertThat(provider.requests).as("(005, FR-060)").hasSize(1);
    }

    /**
     * Sin zona, por omisión: entrega el pronóstico pero no se guarda (005, FR-066), así que las pruebas
     * anteriores a las respuestas guardadas siguen midiendo una llamada por consulta.
     */
    static final class FakeProvider implements DailyForecastProvider {
        final List<String> requests = new ArrayList<>();
        RuntimeException failure;
        Optional<ZoneId> zone = Optional.empty();
        LocalDate firstDay = FIRST;
        /** Si se fija, son los días que entrega en lugar de siete a partir de {@code firstDay}. */
        Optional<List<DailyObservation>> days = Optional.empty();

        @Override
        public ObservedForecast daily(double latitude, double longitude) {
            requests.add(latitude + "|" + longitude);
            if (failure != null) {
                throw failure;
            }
            return new ObservedForecast(days.orElseGet(() -> IntStream.range(0, 7)
                    .mapToObj(i -> new DailyObservation(firstDay.plusDays(i), 3, 24.3, 14.8, 0, 16.6, 30, 8.9,
                            null, null))
                    .toList()), zone);
        }
    }
}
