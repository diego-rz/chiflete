package ar.chiflete.weather.adapter.out.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** {@code chiflete.requests.busy} por proveedor y motivo, con las cuatro combinaciones en 0 al arrancar (005, FR-055). */
class MicrometerUsageMetricsTest {

    private static final String METRIC = "chiflete.requests.busy";

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final MicrometerUsageMetrics metrics = new MicrometerUsageMetrics(registry);

    private double count(String provider, String reason) {
        var counter = registry.find(METRIC).tag("provider", provider).tag("reason", reason).counter();
        assertThat(counter).as("falta %s provider=%s reason=%s", METRIC, provider, reason).isNotNull();
        return counter.count();
    }

    @Test
    void allFourCombinationsExistWithZeroFromTheStart() {
        for (String provider : List.of("open_meteo", "geonames")) {
            for (String reason : List.of("limit_reached", "quota_exhausted")) {
                assertThat(count(provider, reason)).isZero();
            }
        }
        assertThat(registry.find(METRIC).counters()).hasSize(4);
    }

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({
            "OPEN_METEO, LIMIT_REACHED, open_meteo, limit_reached",
            "OPEN_METEO, QUOTA_EXHAUSTED, open_meteo, quota_exhausted",
            "GEONAMES, LIMIT_REACHED, geonames, limit_reached",
            "GEONAMES, QUOTA_EXHAUSTED, geonames, quota_exhausted"})
    void eachRejectionIncrementsOnlyItsCombinationByOne(Provider provider, BusyReason reason, String providerTag,
            String reasonTag) {
        metrics.busy(provider, reason);
        metrics.busy(provider, reason);

        assertThat(count(providerTag, reasonTag)).isEqualTo(2);
        assertThat(registry.find(METRIC).counters()).filteredOn(c -> c.count() > 0).hasSize(1);
    }

    @Test
    void theCountersCarryNothingButTheProviderAndTheReason() {
        assertThat(registry.find(METRIC).counters()).allSatisfy(counter -> assertThat(counter.getId().getTags())
                .extracting(tag -> tag.getKey()).containsExactlyInAnyOrder("provider", "reason"));
    }
}
