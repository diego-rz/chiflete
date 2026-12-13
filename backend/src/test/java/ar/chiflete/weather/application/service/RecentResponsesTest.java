package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ar.chiflete.weather.domain.CityCoordinates;
import ar.chiflete.weather.support.MutableClock;

/**
 * Las respuestas guardadas en memoria (005, FR-060, FR-061, FR-064, research R5): vigencia de 5 minutos
 * desde que respondió el proveedor, máximo con descarte de la obtenida hace más tiempo y seguridad entre
 * hilos. Todo el tiempo sale de un {@link MutableClock}.
 */
class RecentResponsesTest {

    private static final Instant START = Instant.parse("2026-12-13T12:00:00Z");
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    private final MutableClock clock = new MutableClock(START);
    private final RecentResponses<String> recent = new RecentResponses<>(clock);

    private static CityCoordinates city(int n) {
        return new CityCoordinates(n / 100.0, 10.5);
    }

    @Test
    void nothingIsSavedAtFirst() {
        assertThat(recent.find(city(1))).isEmpty();
    }

    @Test
    void aSavedValueIsServedWhileItIsLessThanFiveMinutesOld() {
        recent.put(city(1), "a");

        assertThat(recent.find(city(1))).contains("a");
        clock.advance(FIVE_MINUTES.minusMillis(1));
        assertThat(recent.find(city(1))).as("a los 4 min 59,999 s").contains("a");
    }

    @Test
    void aSavedValueIsNotServedAtFiveMinutesExactly() {
        recent.put(city(1), "a");

        clock.advance(FIVE_MINUTES);

        assertThat(recent.find(city(1))).isEmpty();
    }

    @Test
    void servingDoesNotExtendTheValidity() {
        recent.put(city(1), "a");
        clock.advance(Duration.ofMinutes(4));
        assertThat(recent.find(city(1))).contains("a");

        clock.advance(Duration.ofMinutes(1));

        assertThat(recent.find(city(1))).as("sirvió a los 4 min, pero cuenta desde que se obtuvo").isEmpty();
    }

    @Test
    void anAgeInTheFutureCountsAsExpired() {
        recent.put(city(1), "a");

        clock.advance(Duration.ofSeconds(-1));

        assertThat(recent.find(city(1))).as("el reloj retrocedió: la edad es negativa").isEmpty();
    }

    @Test
    void aValueIsKeyedByTheExactNumericValueOfTheCoordinates() {
        recent.put(new CityCoordinates(1, 2), "a");

        assertThat(recent.find(new CityCoordinates(1.0, 2.00))).contains("a");
        assertThat(recent.find(new CityCoordinates(-0.0, 2))).isEmpty();
        assertThat(recent.find(new CityCoordinates(Math.nextUp(1.0), 2))).isEmpty();
        assertThat(recent.find(new CityCoordinates(2, 1))).isEmpty();

        recent.put(new CityCoordinates(0.0, 5), "zero");
        assertThat(recent.find(new CityCoordinates(-0.0, 5))).contains("zero");
    }

    @Test
    void putAgainReplacesTheValueAndRestartsTheValidity() {
        recent.put(city(1), "old");
        clock.advance(Duration.ofMinutes(4));

        recent.put(city(1), "new");
        clock.advance(Duration.ofMinutes(4));

        assertThat(recent.find(city(1))).contains("new");
        clock.advance(Duration.ofMinutes(1));
        assertThat(recent.find(city(1))).isEmpty();
    }

    @Test
    void atTheMaximumItDiscardsTheOneObtainedLongestAgoNotTheLeastRecentlyUsed() {
        RecentResponses<String> small = new RecentResponses<>(clock, 3);
        small.put(city(1), "1");
        small.put(city(2), "2");
        small.put(city(3), "3");
        // Usarla no la hace más reciente.
        assertThat(small.find(city(1))).contains("1");

        small.put(city(4), "4");

        assertThat(small.find(city(1))).as("la obtenida hace más tiempo").isEmpty();
        assertThat(small.find(city(2))).contains("2");
        assertThat(small.find(city(3))).contains("3");
        assertThat(small.find(city(4))).contains("4");
    }

    @Test
    void updatingAKeyMakesItTheNewestAndDoesNotDiscardAnythingElse() {
        RecentResponses<String> small = new RecentResponses<>(clock, 3);
        small.put(city(1), "1");
        small.put(city(2), "2");
        small.put(city(3), "3");

        small.put(city(1), "1b");
        assertThat(small.find(city(2))).contains("2");
        assertThat(small.find(city(3))).contains("3");
        assertThat(small.find(city(1))).contains("1b");

        small.put(city(4), "4");

        assertThat(small.find(city(2))).as("ahora la obtenida hace más tiempo es la 2").isEmpty();
        assertThat(small.find(city(1))).contains("1b");
    }

    @Test
    void theDefaultMaximumIsOneThousand() {
        for (int i = 0; i < 1500; i++) {
            recent.put(city(i), Integer.toString(i));
        }

        assertThat(recent.find(city(499))).isEmpty();
        assertThat(recent.find(city(500))).contains("500");
        assertThat(recent.find(city(1499))).contains("1499");
        assertThat(recent.size()).isEqualTo(1000);
    }

    @Test
    void anExpiredValueDoesNotKeepAPlaceForever() {
        RecentResponses<String> small = new RecentResponses<>(clock, 2);
        small.put(city(1), "1");
        clock.advance(FIVE_MINUTES);
        assertThat(small.find(city(1))).isEmpty();

        assertThat(small.size()).as("lo vencido se libera al consultarlo").isZero();
    }

    @Test
    void concurrentUseNeverExceedsTheMaximumNorLosesAWrittenValue() throws Exception {
        RecentResponses<String> shared = new RecentResponses<>(clock, 50);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int offset = t * 1000;
            tasks.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < 2000; i++) {
                    CityCoordinates key = city(offset + i % 200);
                    shared.put(key, "v");
                    shared.find(key);
                    shared.find(city(i % 7));
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> task : tasks) {
            task.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(shared.size()).isLessThanOrEqualTo(50);
        CityCoordinates last = city(123_456);
        shared.put(last, "last");
        assertThat(shared.find(last)).contains("last");
    }
}
