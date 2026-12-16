package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import ar.chiflete.weather.application.port.out.WeatherProvider;
import ar.chiflete.weather.application.service.Gates.RecordingMetrics;
import ar.chiflete.weather.domain.CurrentWeather;
import ar.chiflete.weather.domain.WeatherObservation;
import ar.chiflete.weather.support.MutableClock;

class GetCurrentWeatherServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);
    private final RecordingMetrics metrics = new RecordingMetrics();
    private final FakeProvider provider = new FakeProvider();
    private final GetCurrentWeatherService service =
            new GetCurrentWeatherService(provider, clock, Gates.limited(clock, 2, 1_000_000), metrics,
                    new RecentResponses<>(clock));
    private final LogCapture logs = new LogCapture(GetCurrentWeatherService.class);

    @AfterEach
    void detach() {
        logs.close();
    }

    @Test
    void asksTheProviderOnceWithTheGivenCoordinatesAndBuildsTheWeather() {
        CurrentWeather weather = service.current(-31.4135, -64.18105);

        assertThat(provider.requests).containsExactly("-31.4135|-64.18105");
        assertThat(weather.temperature()).contains(20.8);
        assertThat(weather.visibility()).contains(49.26);
        assertThat(weather.stale()).isFalse();
    }

    @Test
    void logsSuccessWithCoordinatesAndDuration() {
        service.current(-31.4135, -64.18105);

        assertThat(logs.events()).hasSize(1);
        Map<String, Object> entry = LogCapture.keyValues(logs.events().getFirst());
        assertThat(entry).containsEntry("operation", "CURRENT_WEATHER")
                .containsEntry("outcome", "SUCCESS")
                .containsEntry("latitude", -31.4135)
                .containsEntry("longitude", -64.18105)
                .containsKey("durationMs");
    }

    @Test
    void rejectsCoordinatesOutOfRangeWithoutCallingTheProvider() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.current(91, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> service.current(-91, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> service.current(0, 181));
        assertThatIllegalArgumentException().isThrownBy(() -> service.current(0, -181));
        assertThatIllegalArgumentException().isThrownBy(() -> service.current(Double.NaN, 0));
        assertThat(provider.requests).isEmpty();
    }

    @Test
    void providerFailuresAreLoggedAndPropagated() {
        provider.failure = new ProviderUnavailableException();
        assertThatThrownBy(() -> service.current(-31.4135, -64.18105)).isInstanceOf(ProviderUnavailableException.class);

        provider.failure = new ProviderTimeoutException();
        assertThatThrownBy(() -> service.current(-31.4135, -64.18105)).isInstanceOf(ProviderTimeoutException.class);

        assertThat(LogCapture.keyValues(logs.events().get(0)))
                .containsEntry("operation", "CURRENT_WEATHER").containsEntry("outcome", "PROVIDER_ERROR")
                .containsEntry("latitude", -31.4135).containsKey("durationMs");
        assertThat(LogCapture.keyValues(logs.events().get(1))).containsEntry("outcome", "TIMEOUT");
    }

    // ---- Topes y pausa (005, FR-001, FR-005, FR-009, FR-054, FR-055) ----

    @Test
    void withTheLimitReachedItDoesNotCallTheProviderAndLogsTheBusyOutcomeWithCoordinates() {
        // Dos ciudades distintas: una repetida se serviría de lo guardado y no consumiría (005, US8).
        service.current(-1.5, -1.5);
        service.current(-2.5, -2.5);
        logs.events().clear();

        assertThatThrownBy(() -> service.current(-31.4135, -64.18105)).isInstanceOfSatisfying(
                ProviderBusyException.class, busy -> {
                    assertThat(busy.provider()).isEqualTo(Provider.OPEN_METEO);
                    assertThat(busy.reason()).isEqualTo(BusyReason.LIMIT_REACHED);
                });

        assertThat(provider.requests).hasSize(2);
        assertThat(logs.events()).hasSize(1);
        assertThat(LogCapture.keyValues(logs.events().getFirst()))
                .containsEntry("operation", "CURRENT_WEATHER")
                .containsEntry("outcome", "SERVICE_BUSY")
                .containsEntry("provider", "OPEN_METEO")
                .containsEntry("reason", "LIMIT_REACHED")
                .containsEntry("latitude", -31.4135)
                .containsKey("durationMs");
        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.OPEN_METEO, BusyReason.LIMIT_REACHED));
    }

    @Test
    void aQuotaNoticeAnswersBusyAndPausesTheProvider() {
        provider.failure = new ProviderQuotaExhaustedException(true);

        assertThatThrownBy(() -> service.current(-31.4135, -64.18105)).isInstanceOf(ProviderBusyException.class);
        assertThatThrownBy(() -> service.current(-31.4135, -64.18105)).isInstanceOf(ProviderBusyException.class);

        assertThat(provider.requests).hasSize(1);
        assertThat(metrics.busy).hasSize(2).allMatch(busy -> busy.reason() == BusyReason.QUOTA_EXHAUSTED);
    }

    @Test
    void anInvalidRequestIsRejectedBeforeTheLimitsAndConsumesNothing() {
        // Dos ciudades distintas: así el tope por minuto queda de verdad alcanzado (005, US8).
        service.current(-1.5, -1.5);
        service.current(-2.5, -2.5);

        assertThatIllegalArgumentException().isThrownBy(() -> service.current(91, 0));

        assertThat(metrics.busy).isEmpty();
    }


    // ---- Respuestas guardadas (005, US8) ----

    private static final double LAT = -31.4135;
    private static final double LON = -64.18105;

    private List<Map<String, Object>> successLines() {
        return logs.events().stream().map(LogCapture::keyValues)
                .filter(entry -> "SUCCESS".equals(entry.get("outcome"))).toList();
    }

    @Test
    void aRepeatedCityIsServedFromWhatIsSavedWithoutCallingTheProvider() {
        CurrentWeather first = service.current(LAT, LON);
        clock.advance(Duration.ofMinutes(2));
        CurrentWeather second = service.current(LAT, LON);
        CurrentWeather third = service.current(LAT, LON);

        assertThat(provider.requests).as("(005, FR-013) una sola llamada").hasSize(1);
        assertThat(second).isEqualTo(first);
        assertThat(third).isEqualTo(first);
    }

    @Test
    void theSavedResponseExpiresFiveMinutesAfterTheProviderAnswered() {
        service.current(LAT, LON);
        clock.advance(Duration.ofMinutes(5).minusMillis(1));
        service.current(LAT, LON);
        assertThat(provider.requests).as("(005, FR-061) a los 4 min 59,999 s").hasSize(1);

        clock.advance(Duration.ofMillis(1));
        service.current(LAT, LON);

        assertThat(provider.requests).as("(005, FR-061) a los 5 min exactos se vuelve a pedir").hasSize(2);
    }

    @Test
    void theLogSaysWhetherTheResponseWasSavedWithTheSameKeysInBothCases() {
        service.current(LAT, LON);
        service.current(LAT, LON);

        List<Map<String, Object>> lines = successLines();
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("saved", false);
        assertThat(lines.get(1)).containsEntry("saved", true)
                .containsEntry("operation", "CURRENT_WEATHER")
                .containsEntry("latitude", LAT)
                .containsEntry("longitude", LON);
        assertThat(lines.get(1).keySet()).as("(005, FR-072) sin ningún otro dato")
                .containsExactlyInAnyOrderElementsOf(lines.get(0).keySet());
    }

    @Test
    void successfulResponsesAreCountedBySourceAndFailuresAreNot() {
        service.current(LAT, LON);
        service.current(LAT, LON);
        provider.failure = new ProviderUnavailableException();
        assertThatThrownBy(() -> service.current(-1.5, -1.5)).isInstanceOf(ProviderUnavailableException.class);

        assertThat(metrics.responses).as("(005, FR-073)").containsExactly(
                new RecordingMetrics.Response(ResponseData.CURRENT_WEATHER, ResponseSource.PROVIDER),
                new RecordingMetrics.Response(ResponseData.CURRENT_WEATHER, ResponseSource.SAVED));
    }

    @Test
    void aFailureIsNotSavedSoTheProviderIsCalledAgain() {
        provider.failure = new ProviderUnavailableException();
        assertThatThrownBy(() -> service.current(LAT, LON)).isInstanceOf(ProviderUnavailableException.class);
        // Un minuto entre llamadas: los fallos también consumen del tope de 2 por minuto.
        clock.advance(Duration.ofMinutes(1));
        provider.failure = new ProviderTimeoutException();
        assertThatThrownBy(() -> service.current(LAT, LON)).isInstanceOf(ProviderTimeoutException.class);
        clock.advance(Duration.ofMinutes(1));
        provider.failure = null;

        service.current(LAT, LON);
        service.current(LAT, LON);

        assertThat(provider.requests).as("(005, FR-063) dos fallos y una respuesta correcta").hasSize(3);
    }

    @Test
    void aSavedResponseIsServedWithTheLimitReachedAndDoesNotConsume() {
        service.current(LAT, LON);
        service.current(-2.5, -2.5);
        assertThatThrownBy(() -> service.current(-3.5, -3.5)).isInstanceOf(ProviderBusyException.class);

        for (int i = 0; i < 20; i++) {
            service.current(LAT, LON);
        }

        assertThat(provider.requests).as("(005, FR-065)").hasSize(2);
        assertThat(metrics.busy).as("servir lo guardado no es una saturación").hasSize(1);
    }

    @Test
    void aSavedResponseDoesNotConsumeFromTheLimit() {
        service.current(LAT, LON);
        for (int i = 0; i < 20; i++) {
            service.current(LAT, LON);
        }

        // El tope es 2 por minuto: lo guardado no gastó ninguno de los dos.
        service.current(-2.5, -2.5);

        assertThat(provider.requests).hasSize(2);
        assertThat(metrics.busy).isEmpty();
    }

    @Test
    void aSavedResponseIsServedWhileTheProviderIsPausedOrDown() {
        service.current(LAT, LON);
        provider.failure = new ProviderQuotaExhaustedException(true);
        assertThatThrownBy(() -> service.current(-2.5, -2.5)).isInstanceOf(ProviderBusyException.class);

        clock.advance(Duration.ofSeconds(30));
        assertThat(service.current(LAT, LON).temperature()).as("(005, FR-065) en pausa").contains(20.8);

        provider.failure = new ProviderUnavailableException();
        assertThat(service.current(LAT, LON).temperature()).as("(005, FR-065) caído").contains(20.8);
        assertThat(provider.requests).hasSize(2);

        clock.advance(Duration.ofMinutes(5));
        assertThatThrownBy(() -> service.current(LAT, LON)).as("vencida, falla como antes")
                .isInstanceOf(ProviderUnavailableException.class);
    }

    @Test
    void anInvalidRequestIsRejectedBeforeLookingAtWhatIsSaved() {
        service.current(0, 0);

        assertThatIllegalArgumentException().isThrownBy(() -> service.current(91, 0));

        assertThat(provider.requests).hasSize(1);
        assertThat(successLines()).hasSize(1);
    }

    @Test
    void theStaleMarkIsComputedOnEveryRequestAndTheObservationTimeIsTheOriginal() {
        provider.observedAt = NOW.minus(Duration.ofMinutes(119));

        CurrentWeather first = service.current(LAT, LON);
        clock.advance(Duration.ofMinutes(1));
        CurrentWeather atTwoHours = service.current(LAT, LON);
        clock.advance(Duration.ofSeconds(1));
        CurrentWeather later = service.current(LAT, LON);

        assertThat(first.stale()).isFalse();
        assertThat(atTwoHours.stale()).as("(005, FR-067) 2 h exactas todavía no es más de 2 h").isFalse();
        assertThat(later.stale()).as("(005, FR-067)").isTrue();
        assertThat(later.observedAt()).as("(005, FR-068) la hora de la observación, no la de la entrega")
                .isEqualTo(first.observedAt());
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void negativeZeroAndZeroAreTheSameCity() {
        service.current(-0.0, 10);
        service.current(0.0, 10);

        assertThat(provider.requests).as("(005, FR-060)").hasSize(1);
    }

    static final class FakeProvider implements WeatherProvider {
        final List<String> requests = new ArrayList<>();
        RuntimeException failure;
        Instant observedAt = NOW.minusSeconds(900);

        @Override
        public WeatherObservation current(double latitude, double longitude) {
            requests.add(latitude + "|" + longitude);
            if (failure != null) {
                throw failure;
            }
            return new WeatherObservation(observedAt, 20.8, 0.0, 3.6, 198, 69, 1010.9, 49260.0, null, null);
        }
    }
}
