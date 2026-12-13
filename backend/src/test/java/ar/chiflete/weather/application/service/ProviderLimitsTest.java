package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ar.chiflete.weather.application.service.ProviderLimits.Limit;

/** Los topes de un proveedor son pares (período, máximo) con máximo entero y positivo (005, FR-004). */
class ProviderLimitsTest {

    @Test
    void keepsTheLimitsInTheGivenOrder() {
        ProviderLimits limits = new ProviderLimits(
                List.of(new Limit(Duration.ofMinutes(1), 480), new Limit(Duration.ofHours(1), 4000)));

        assertThat(limits.limits()).containsExactly(
                new Limit(Duration.ofMinutes(1), 480), new Limit(Duration.ofHours(1), 4000));
    }

    @Test
    void requiresAtLeastOneLimit() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ProviderLimits(List.of()));
        assertThatNullPointerException().isThrownBy(() -> new ProviderLimits(null));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void aMaximumThatIsNotPositiveIsRejected(int max) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(Duration.ofMinutes(1), max));
    }

    @Test
    void aPeriodThatIsNotPositiveIsRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(Duration.ZERO, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(Duration.ofSeconds(-1), 1));
    }
}
