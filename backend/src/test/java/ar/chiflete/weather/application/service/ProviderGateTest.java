package ar.chiflete.weather.application.service;

import static ar.chiflete.weather.application.port.out.BusyReason.LIMIT_REACHED;
import static ar.chiflete.weather.application.port.out.BusyReason.QUOTA_EXHAUSTED;
import static ar.chiflete.weather.application.port.out.Provider.GEONAMES;
import static ar.chiflete.weather.application.port.out.Provider.OPEN_METEO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.service.ProviderGate.Reservation;
import ar.chiflete.weather.application.service.ProviderLimits.Limit;
import ar.chiflete.weather.support.MutableClock;

/**
 * Topes, pausas y reservas de {@link ProviderGate} (005, FR-001, FR-002, FR-005, FR-007, FR-008,
 * research R1). Todo el tiempo sale de un {@link MutableClock}: ningún caso espera de verdad.
 */
class ProviderGateTest {

    private static final Instant START = Instant.parse("2026-12-13T12:00:00Z");
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofHours(24);
    private static final Duration JUST_UNDER_A_MINUTE = Duration.ofMillis(59_999);

    private final MutableClock clock = new MutableClock(START);

    /** Open-Meteo: 3 por minuto, 5 por hora y 8 por día. GeoNames: 6 créditos por hora y 9 por día. */
    private ProviderGate gate() {
        return gate(3, 5, 8, 6, 9);
    }

    private ProviderGate gate(int perMinute, int perHour, int perDay, int geoNamesPerHour, int geoNamesPerDay) {
        return new ProviderGate(Map.of(
                OPEN_METEO, new ProviderLimits(List.of(new Limit(MINUTE, perMinute), new Limit(HOUR, perHour),
                        new Limit(DAY, perDay))),
                GEONAMES, new ProviderLimits(List.of(new Limit(HOUR, geoNamesPerHour),
                        new Limit(DAY, geoNamesPerDay)))), clock);
    }

    /** Una llamada completa a un proveedor que termina bien. */
    private static void callOnce(ProviderGate gate, Provider provider) {
        gate.call(provider, () -> "ok");
    }

    private static ProviderBusyException busyOf(Runnable action) {
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(action::run);
        assertThat(thrown).isInstanceOf(ProviderBusyException.class);
        return (ProviderBusyException) thrown;
    }

    private static void assertBusy(Runnable action, Provider provider, BusyReason reason) {
        ProviderBusyException busy = busyOf(action);
        assertThat(busy.provider()).isEqualTo(provider);
        assertThat(busy.reason()).isEqualTo(reason);
    }

    // ---- Topes por período ----

    @Test
    void admitsUpToTheMinuteLimitAndRejectsTheNext() {
        ProviderGate gate = gate();
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }

        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void aFinishedCallCountsUntilTheWholePeriodHasPassed() {
        ProviderGate gate = gate();
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }

        clock.advance(JUST_UNDER_A_MINUTE);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);

        clock.advance(Duration.ofMillis(1));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void theHourLimitAppliesEvenWhenTheMinuteIsFree() {
        ProviderGate gate = gate(3, 5, 100, 6, 9);
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }
        clock.advance(Duration.ofSeconds(61));
        for (int i = 0; i < 2; i++) {
            callOnce(gate, OPEN_METEO);
        }
        clock.advance(Duration.ofSeconds(61));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);

        // Pasada la hora de la primera tanda, quedan 2 en la hora y caben 3.
        clock.set(START.plus(HOUR).minusMillis(1));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.set(START.plus(HOUR));
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void theDayLimitAppliesEvenWhenTheHourIsFree() {
        ProviderGate gate = gate(3, 100, 5, 6, 9);
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }
        clock.advance(Duration.ofSeconds(61));
        for (int i = 0; i < 2; i++) {
            callOnce(gate, OPEN_METEO);
        }
        clock.advance(HOUR);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);

        clock.set(START.plus(DAY).minusMillis(1));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.set(START.plus(DAY));
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void geoNamesCostsThreeCreditsPerCall() {
        ProviderGate gate = gate();
        callOnce(gate, GEONAMES);
        callOnce(gate, GEONAMES);

        assertBusy(() -> callOnce(gate, GEONAMES), GEONAMES, LIMIT_REACHED);
        clock.advance(HOUR);
        callOnce(gate, GEONAMES);
    }

    @Test
    void aCallThatCostsMoreThanTheLimitIsNeverAdmitted() {
        ProviderGate gate = gate(3, 5, 8, 2, 9);

        assertBusy(() -> callOnce(gate, GEONAMES), GEONAMES, LIMIT_REACHED);
    }

    // ---- Todo o nada con dos proveedores ----

    @Test
    void reservesBothProvidersOrNeither() {
        ProviderGate gate = gate();
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }

        assertBusy(() -> gate.acquire(GEONAMES, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);

        // GeoNames no quedó retenido: caben sus dos identificaciones.
        callOnce(gate, GEONAMES);
        callOnce(gate, GEONAMES);
    }

    @Test
    void aRejectedReservationLeavesNothingInFlight() {
        ProviderGate gate = gate(3, 5, 8, 3, 9);
        callOnce(gate, GEONAMES);

        assertBusy(() -> gate.acquire(GEONAMES, OPEN_METEO), GEONAMES, LIMIT_REACHED);

        // Open-Meteo conserva sus 3: el rechazo no reservó su llamada.
        for (int i = 0; i < 3; i++) {
            callOnce(gate, OPEN_METEO);
        }
    }

    @Test
    void withBothProvidersAtTheirLimitTheFirstOneRequestedIsReported() {
        ProviderGate gate = gate(1, 5, 8, 3, 9);
        callOnce(gate, OPEN_METEO);
        callOnce(gate, GEONAMES);

        assertBusy(() -> gate.acquire(GEONAMES, OPEN_METEO), GEONAMES, LIMIT_REACHED);
        assertBusy(() -> gate.acquire(OPEN_METEO, GEONAMES), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void aReservationCountsItsConsumptionAgainstTheLimitWhileItIsOpen() {
        ProviderGate gate = gate();
        try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
            // GeoNames: 3 de 6 reservados; Open-Meteo: 1 de 3.
            callOnce(gate, GEONAMES);
            assertBusy(() -> callOnce(gate, GEONAMES), GEONAMES, LIMIT_REACHED);
            callOnce(gate, OPEN_METEO);
            callOnce(gate, OPEN_METEO);
            assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
            assertThat(reservation).isNotNull();
        }
    }

    // ---- El consumo en curso no caduca; su período empieza al terminar la llamada (R1) ----

    @Test
    void anInFlightReservationNeverExpires() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        Reservation reservation = gate.acquire(OPEN_METEO);

        clock.advance(Duration.ofHours(30));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);

        reservation.close();
    }

    @Test
    void thePeriodOfAReservedCallStartsWhenItFinishes() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        Instant[] finishedAt = new Instant[1];

        try (Reservation reservation = gate.acquire(OPEN_METEO)) {
            // Entre la reserva y la llamada pasan 30 s, y la llamada dura otros 4 s.
            clock.advance(Duration.ofSeconds(30));
            reservation.call(OPEN_METEO, () -> {
                clock.advance(Duration.ofSeconds(4));
                finishedAt[0] = clock.instant();
                return "ok";
            });
        }

        clock.set(finishedAt[0].plus(JUST_UNDER_A_MINUTE));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.set(finishedAt[0].plus(MINUTE));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void withTheClockAdvancingBetweenGeoNamesAndOpenMeteoNoWindowExceedsTheLimit() {
        ProviderGate gate = gate(4, 100, 100, 100, 100);
        List<Instant> openMeteoStarts = new ArrayList<>();
        List<Instant> openMeteoEnds = new ArrayList<>();

        // Una tanda de identificaciones: GeoNames tarda 2 s y Open-Meteo, 1 s.
        for (int i = 0; i < 4; i++) {
            try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
                reservation.call(GEONAMES, () -> {
                    clock.advance(Duration.ofSeconds(2));
                    return "id";
                });
                reservation.call(OPEN_METEO, () -> {
                    openMeteoStarts.add(clock.instant());
                    clock.advance(Duration.ofSeconds(1));
                    openMeteoEnds.add(clock.instant());
                    return "city";
                });
            }
        }
        // Demanda continua mientras se cumplen los 60 s y después.
        Instant until = START.plusSeconds(200);
        while (clock.instant().isBefore(until)) {
            try {
                gate.call(OPEN_METEO, () -> {
                    openMeteoStarts.add(clock.instant());
                    clock.advance(Duration.ofSeconds(3));
                    openMeteoEnds.add(clock.instant());
                    return "ok";
                });
            } catch (ProviderBusyException busy) {
                clock.advance(Duration.ofSeconds(1));
            }
        }

        assertThat(openMeteoStarts.size()).isGreaterThan(4);
        assertThat(maxIn(openMeteoStarts, MINUTE)).isLessThanOrEqualTo(4);
        assertThat(maxIn(openMeteoEnds, MINUTE)).isLessThanOrEqualTo(4);
    }

    private static int maxIn(List<Instant> instants, Duration period) {
        int best = 0;
        for (int first = 0; first < instants.size(); first++) {
            int count = 0;
            for (Instant other : instants) {
                Duration after = Duration.between(instants.get(first), other);
                if (!after.isNegative() && after.compareTo(period) < 0) {
                    count++;
                }
            }
            best = Math.max(best, count);
        }
        return best;
    }

    // ---- Toda reserva se cierra, y no se devuelve consumo ----

    @Test
    void aSuccessfulCallEndsItsConsumption() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        callOnce(gate, OPEN_METEO);

        // Terminada: ya no está en curso, y cuenta solo durante el período.
        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aCallThatFailsWithAnExceptionEndsItsConsumptionAndPropagatesIt() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        IllegalStateException failure = new IllegalStateException("fallo");

        assertThatThrownBy(() -> gate.call(OPEN_METEO, () -> {
            throw failure;
        })).isSameAs(failure);

        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aCallThatFailsWithAnErrorEndsItsConsumption() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        AssertionError failure = new AssertionError("error grave");

        assertThatThrownBy(() -> gate.call(OPEN_METEO, () -> {
            throw failure;
        })).isSameAs(failure);

        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void closingEndsTheConsumptionOfTheCallsThatNeverHappened() {
        ProviderGate gate = gate(2, 5, 8, 6, 9);
        try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
            reservation.call(GEONAMES, () -> "id");
            // No llegó a llamar a Open-Meteo: su consumo no se devuelve.
        }

        callOnce(gate, OPEN_METEO);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void closingAReservationThatNeverCalledReleasesTheInFlightConsumption() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        gate.acquire(OPEN_METEO).close();

        // Pasó a terminado con el instante del cierre: el período empieza ahí.
        clock.advance(JUST_UNDER_A_MINUTE);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.advance(Duration.ofMillis(1));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void closingTwiceChangesNothing() {
        ProviderGate gate = gate(2, 5, 8, 6, 9);
        Reservation reservation = gate.acquire(OPEN_METEO);

        reservation.close();
        reservation.close();
        clock.advance(Duration.ofSeconds(10));
        reservation.close();

        // Solo se contó una vez: queda una llamada en el minuto.
        callOnce(gate, OPEN_METEO);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void closingAfterTheCallsHappenedDoesNotCountThemAgain() {
        ProviderGate gate = gate(2, 5, 8, 6, 9);
        try (Reservation reservation = gate.acquire(OPEN_METEO)) {
            reservation.call(OPEN_METEO, () -> "ok");
        }

        callOnce(gate, OPEN_METEO);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @Test
    void anExceptionBetweenTheCallsStillClosesTheReservation() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);

        assertThatThrownBy(() -> {
            try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
                reservation.call(GEONAMES, () -> {
                    throw new IllegalStateException("fallo del proveedor");
                });
            }
        }).isInstanceOf(IllegalStateException.class);

        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aReservationCannotMakeMoreCallsThanItReserved() {
        ProviderGate gate = gate();
        try (Reservation reservation = gate.acquire(OPEN_METEO)) {
            reservation.call(OPEN_METEO, () -> "ok");

            assertThatIllegalStateException().isThrownBy(() -> reservation.call(OPEN_METEO, () -> "otra"));
            assertThatIllegalStateException().isThrownBy(() -> reservation.call(GEONAMES, () -> "no reservada"));
        }
    }

    @Test
    void aClosedReservationCannotCall() {
        ProviderGate gate = gate();
        Reservation reservation = gate.acquire(OPEN_METEO);
        reservation.close();

        assertThatIllegalStateException().isThrownBy(() -> reservation.call(OPEN_METEO, () -> "tarde"));
    }

    // ---- El reloj retrocede ----

    @Test
    void whenTheClockGoesBackwardsTheWindowIsLongerNotShorter() {
        ProviderGate gate = gate(2, 5, 8, 6, 9);
        callOnce(gate, OPEN_METEO);
        Instant firstEnd = clock.instant();

        // El reloj retrocede mucho y termina otra llamada: se anota con el instante del último, no antes.
        clock.set(firstEnd.minus(Duration.ofSeconds(100)));
        callOnce(gate, OPEN_METEO);

        clock.set(firstEnd.plusSeconds(30));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.set(firstEnd.plus(JUST_UNDER_A_MINUTE));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
        clock.set(firstEnd.plus(MINUTE));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void whileTheClockIsBehindNothingExpires() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        callOnce(gate, OPEN_METEO);

        clock.advance(Duration.ofSeconds(-30));

        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    // ---- Pausa por cupo agotado (FR-005) ----

    private static Runnable noticeFrom(ProviderGate gate, Provider provider, boolean perMinute) {
        return () -> gate.call(provider, () -> {
            throw new ProviderQuotaExhaustedException(perMinute);
        });
    }

    @Test
    void aMinuteNoticePausesTheProviderSixtySeconds() {
        ProviderGate gate = gate();

        assertBusy(noticeFrom(gate, OPEN_METEO, true), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.advance(JUST_UNDER_A_MINUTE);
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
        clock.advance(Duration.ofMillis(1));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void anyOtherNoticePausesTheProviderFifteenMinutes() {
        ProviderGate gate = gate();

        assertBusy(noticeFrom(gate, OPEN_METEO, false), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.advance(Duration.ofMinutes(15).minusMillis(1));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
        clock.advance(Duration.ofMillis(1));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void thePauseOfOneProviderDoesNotAffectTheOther() {
        ProviderGate gate = gate();

        assertBusy(noticeFrom(gate, GEONAMES, false), GEONAMES, QUOTA_EXHAUSTED);

        callOnce(gate, OPEN_METEO);
        assertBusy(() -> gate.acquire(GEONAMES, OPEN_METEO), GEONAMES, QUOTA_EXHAUSTED);
    }

    @Test
    void aReservationWithAProviderInPauseDoesNotReserveTheOther() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        assertBusy(noticeFrom(gate, GEONAMES, false), GEONAMES, QUOTA_EXHAUSTED);
        clock.advance(Duration.ofMinutes(5));

        assertBusy(() -> gate.acquire(OPEN_METEO, GEONAMES), GEONAMES, QUOTA_EXHAUSTED);

        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aPauseReportsQuotaExhaustedEvenIfTheLimitIsAlsoReached() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        assertBusy(noticeFrom(gate, OPEN_METEO, false), OPEN_METEO, QUOTA_EXHAUSTED);

        // El aviso también consumió el único cupo del minuto.
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
    }

    @Test
    void aShorterNoticeDoesNotShortenALongerPause() {
        ProviderGate gate = gate(10, 100, 100, 100, 100);
        Instant[] longEnd = new Instant[1];

        // La llamada A, en vuelo, recibe un aviso de 60 s después de que otra petición haya recibido uno de 15 min.
        assertBusy(() -> gate.call(OPEN_METEO, () -> {
            assertBusy(noticeFrom(gate, OPEN_METEO, false), OPEN_METEO, QUOTA_EXHAUSTED);
            longEnd[0] = clock.instant().plus(Duration.ofMinutes(15));
            clock.advance(Duration.ofSeconds(5));
            throw new ProviderQuotaExhaustedException(true);
        }), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.set(longEnd[0].minusMillis(1));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
        clock.set(longEnd[0]);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aLongerNoticeExtendsAShorterPause() {
        ProviderGate gate = gate(10, 100, 100, 100, 100);
        Instant[] longEnd = new Instant[1];

        assertBusy(() -> gate.call(OPEN_METEO, () -> {
            assertBusy(noticeFrom(gate, OPEN_METEO, true), OPEN_METEO, QUOTA_EXHAUSTED);
            clock.advance(Duration.ofSeconds(5));
            longEnd[0] = clock.instant().plus(Duration.ofMinutes(15));
            throw new ProviderQuotaExhaustedException(false);
        }), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.set(longEnd[0].minusMillis(1));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
        clock.set(longEnd[0]);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aNewNoticeAfterThePauseEndsStartsAnotherPause() {
        ProviderGate gate = gate();
        assertBusy(noticeFrom(gate, OPEN_METEO, true), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.advance(Duration.ofSeconds(61));
        assertBusy(noticeFrom(gate, OPEN_METEO, true), OPEN_METEO, QUOTA_EXHAUSTED);

        clock.advance(Duration.ofSeconds(59));
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, QUOTA_EXHAUSTED);
        clock.advance(Duration.ofSeconds(1));
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void theCallThatReceivesTheNoticeEndsItsConsumption() {
        ProviderGate gate = gate(1, 5, 8, 6, 9);
        assertBusy(noticeFrom(gate, OPEN_METEO, true), OPEN_METEO, QUOTA_EXHAUSTED);

        // Terminada la pausa, ya no está en curso: solo cuenta el minuto de su final.
        clock.advance(MINUTE);
        callOnce(gate, OPEN_METEO);
    }

    @Test
    void aPauseAppearingBetweenTheReservationAndTheCallStopsTheCallButClosesTheReservation() {
        ProviderGate gate = gate(10, 100, 100, 100, 100);
        AtomicBoolean called = new AtomicBoolean();

        try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
            reservation.call(GEONAMES, () -> "id");
            // Mientras tanto, otra petición recibe un aviso de Open-Meteo.
            assertBusy(noticeFrom(gate, OPEN_METEO, false), OPEN_METEO, QUOTA_EXHAUSTED);

            assertBusy(() -> reservation.call(OPEN_METEO, () -> {
                called.set(true);
                return "city";
            }), OPEN_METEO, QUOTA_EXHAUSTED);
        }

        assertThat(called).isFalse();
    }

    // ---- La llamada va fuera del cerrojo ----

    @Test
    void theCallRunsOutsideTheLock() throws Exception {
        ProviderGate gate = gate(2, 5, 8, 6, 9);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch leave = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> slow = pool.submit(() -> gate.call(OPEN_METEO, () -> {
                inside.countDown();
                try {
                    leave.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "ok";
            }));
            assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

            // Mientras la llamada lenta sigue, otra petición reserva y llama sin esperarla.
            Future<String> other = pool.submit(() -> gate.call(OPEN_METEO, () -> "otra"));
            assertThat(other.get(5, TimeUnit.SECONDS)).isEqualTo("otra");
            // Y una tercera se rechaza al instante: la lenta sigue contando como en curso.
            Future<ProviderBusyException> third = pool.submit(() -> busyOf(() -> callOnce(gate, OPEN_METEO)));
            assertThat(third.get(5, TimeUnit.SECONDS).reason()).isEqualTo(LIMIT_REACHED);
            leave.countDown();
            assertThat(slow.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
        }
    }

    // ---- Concurrencia ----

    @RepeatedTest(5)
    void simultaneousDemandNeverAdmitsMoreThanTheLimit() throws Exception {
        int limit = 50;
        ProviderGate gate = gate(limit, 1000, 1000, 1000, 1000);
        int demand = 10 * limit;
        AtomicInteger served = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        AtomicInteger inCall = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < demand; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    try {
                        gate.call(OPEN_METEO, () -> {
                            peak.accumulateAndGet(inCall.incrementAndGet(), Math::max);
                            Thread.yield();
                            inCall.decrementAndGet();
                            return "ok";
                        });
                        served.incrementAndGet();
                    } catch (ProviderBusyException busy) {
                        rejected.incrementAndGet();
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(served.get()).isEqualTo(limit);
        assertThat(rejected.get()).isEqualTo(demand - limit);
        assertThat(peak.get()).isLessThanOrEqualTo(limit);
        // Nada quedó en curso: pasado el período, vuelve el tope completo.
        clock.advance(MINUTE);
        for (int i = 0; i < limit; i++) {
            callOnce(gate, OPEN_METEO);
        }
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @RepeatedTest(5)
    void simultaneousReservationsOfTwoProvidersAreAllOrNothing() throws Exception {
        // GeoNames admite 8 identificaciones y Open-Meteo 12: lo que limita es GeoNames.
        ProviderGate gate = gate(12, 1000, 1000, 24, 1000);
        int demand = 100;
        AtomicInteger served = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < demand; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
                        reservation.call(GEONAMES, () -> "id");
                        reservation.call(OPEN_METEO, () -> "city");
                        served.incrementAndGet();
                    } catch (ProviderBusyException busy) {
                        // Rechazada sin reservar nada.
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(served.get()).isEqualTo(8);
        // Las 4 llamadas de Open-Meteo que sobran no quedaron reservadas por las rechazadas.
        for (int i = 0; i < 4; i++) {
            callOnce(gate, OPEN_METEO);
        }
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    @RepeatedTest(5)
    void reservationsThatAreClosedInDifferentWaysLeaveNothingInFlight() throws Exception {
        ProviderGate gate = gate(1000, 1000, 1000, 1000, 1000);
        int tasks = 400;
        CountDownLatch go = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < tasks; i++) {
                int kind = i % 5;
                futures.add(pool.submit(() -> {
                    go.await();
                    try (Reservation reservation = gate.acquire(GEONAMES, OPEN_METEO)) {
                        switch (kind) {
                            case 0 -> {
                                reservation.call(GEONAMES, () -> "id");
                                reservation.call(OPEN_METEO, () -> "city");
                            }
                            case 1 -> reservation.call(GEONAMES, () -> {
                                throw new IllegalStateException("fallo");
                            });
                            case 2 -> reservation.call(GEONAMES, () -> {
                                throw new AssertionError("error");
                            });
                            case 3 -> reservation.call(GEONAMES, () -> {
                                throw new ProviderQuotaExhaustedException(true);
                            });
                            default -> {
                                // No llega a llamar.
                            }
                        }
                    } catch (IllegalStateException | AssertionError | ProviderBusyException expected) {
                        // Es el resultado esperado de los casos de fallo.
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        // Todo terminó: pasada la pausa (60 s) y el período mayor ya no queda nada retenido.
        clock.advance(Duration.ofHours(25));
        for (int i = 0; i < 1000; i++) {
            callOnce(gate, OPEN_METEO);
        }
        assertBusy(() -> callOnce(gate, OPEN_METEO), OPEN_METEO, LIMIT_REACHED);
    }

    // ---- Validación de los topes ----

    @Test
    void everyProviderMustHaveLimits() {
        Map<Provider, ProviderLimits> onlyOne = new LinkedHashMap<>();
        onlyOne.put(OPEN_METEO, new ProviderLimits(List.of(new Limit(MINUTE, 1))));

        assertThatIllegalArgumentException().isThrownBy(() -> new ProviderGate(onlyOne, clock));
    }

    @Test
    void theExceptionsCarryNoMessageNorCause() {
        ProviderBusyException busy = new ProviderBusyException(OPEN_METEO, LIMIT_REACHED);
        ProviderQuotaExhaustedException notice = new ProviderQuotaExhaustedException(true);

        assertThat(busy.getMessage()).isNull();
        assertThat(busy.getCause()).isNull();
        assertThat(busy.getSuppressed()).isEmpty();
        assertThat(notice.getMessage()).isNull();
        assertThat(notice.getCause()).isNull();
        assertThat(notice.perMinute()).isTrue();
        assertThat(new ProviderQuotaExhaustedException(false).perMinute()).isFalse();
    }

    @Test
    void providersHaveTheirCostPerCall() {
        assertThat(OPEN_METEO.cost()).isEqualTo(1);
        assertThat(GEONAMES.cost()).isEqualTo(3);
    }
}
