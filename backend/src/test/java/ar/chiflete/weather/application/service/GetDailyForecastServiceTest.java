package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import ar.chiflete.weather.application.service.Gates.RecordingMetrics;
import ar.chiflete.weather.domain.DailyForecast;
import ar.chiflete.weather.domain.DailyObservation;
import ar.chiflete.weather.support.MutableClock;

class GetDailyForecastServiceTest {

    private static final LocalDate FIRST = LocalDate.parse("2026-12-04");

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T12:00:00Z"));
    private final RecordingMetrics metrics = new RecordingMetrics();
    private final FakeProvider provider = new FakeProvider();
    private final GetDailyForecastService service =
            new GetDailyForecastService(provider, Gates.limited(clock, 2, 1_000_000), metrics);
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
        provider.days = List.of();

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

    static final class FakeProvider implements DailyForecastProvider {
        final List<String> requests = new ArrayList<>();
        RuntimeException failure;
        List<DailyObservation> days = IntStream.range(0, 7)
                .mapToObj(i -> new DailyObservation(FIRST.plusDays(i), 3, 24.3, 14.8, 0, 16.6, 30, 8.9, null, null))
                .toList();

        @Override
        public List<DailyObservation> daily(double latitude, double longitude) {
            requests.add(latitude + "|" + longitude);
            if (failure != null) {
                throw failure;
            }
            return days;
        }
    }
}
