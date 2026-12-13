package ar.chiflete.weather.adapter.out.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ResponseData;
import ar.chiflete.weather.application.port.out.ResponseSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * {@code chiflete.requests.busy} por proveedor y motivo (005, FR-055) y {@code chiflete.responses} por dato y
 * origen (005, FR-073), con todas las combinaciones en 0 al arrancar.
 */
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

    // ---- chiflete.responses (005, FR-073) ----

    private static final String RESPONSES = "chiflete.responses";

    private double responses(String data, String source) {
        var counter = registry.find(RESPONSES).tag("data", data).tag("source", source).counter();
        assertThat(counter).as("falta %s data=%s source=%s", RESPONSES, data, source).isNotNull();
        return counter.count();
    }

    @Test
    void allFourResponseCombinationsExistWithZeroFromTheStart() {
        for (String data : List.of("current_weather", "daily_forecast")) {
            for (String source : List.of("saved", "provider")) {
                assertThat(responses(data, source)).isZero();
            }
        }
        assertThat(registry.find(RESPONSES).counters()).hasSize(4);
    }

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({
            "CURRENT_WEATHER, SAVED, current_weather, saved",
            "CURRENT_WEATHER, PROVIDER, current_weather, provider",
            "DAILY_FORECAST, SAVED, daily_forecast, saved",
            "DAILY_FORECAST, PROVIDER, daily_forecast, provider"})
    void eachResponseIncrementsOnlyItsCombinationByOne(ResponseData data, ResponseSource source, String dataTag,
            String sourceTag) {
        metrics.response(data, source);
        metrics.response(data, source);

        assertThat(responses(dataTag, sourceTag)).isEqualTo(2);
        assertThat(registry.find(RESPONSES).counters()).filteredOn(c -> c.count() > 0).hasSize(1);
    }

    @Test
    void theResponseCountersCarryNothingButTheDataAndTheSource() {
        assertThat(registry.find(RESPONSES).counters()).allSatisfy(counter -> assertThat(counter.getId().getTags())
                .extracting(tag -> tag.getKey()).containsExactlyInAnyOrder("data", "source"));
    }
}
