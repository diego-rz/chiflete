package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/**
 * Ubicación del usuario: validada y con precisión reducida a 2 decimales (~1 km) al construirse,
 * con el mismo redondeo que el navegador (FR-018, data-model.md).
 */
class UserLocationTest {

    @Test
    void roundsBothCoordinatesToTwoDecimals() {
        UserLocation location = new UserLocation(-31.41666, -64.18333);

        assertThat(location.latitude()).isEqualTo(-31.42);
        assertThat(location.longitude()).isEqualTo(-64.18);
    }

    @Test
    void roundsHalvesUpLikeJavaScriptMathRound() {
        // Math.round(-3141.5) = -3141, igual que en JavaScript.
        assertThat(new UserLocation(-31.415, 0).latitude()).isEqualTo(-31.41);
        assertThat(new UserLocation(0, 12.345).longitude()).isEqualTo(12.35);
    }

    @Test
    void acceptsTheLimits() {
        UserLocation location = new UserLocation(-90, 180);

        assertThat(location.latitude()).isEqualTo(-90.0);
        assertThat(location.longitude()).isEqualTo(180.0);
    }

    @ParameterizedTest
    @CsvSource({
            "90.01, 0",
            "-90.01, 0",
            "0, 180.01",
            "0, -180.01",
            "NaN, 0",
            "0, NaN",
            "Infinity, 0",
            "0, -Infinity"})
    void rejectsOutOfRangeValuesWithoutEchoingThem(double latitude, double longitude) {
        assertThatThrownBy(() -> new UserLocation(latitude, longitude))
                .isInstanceOf(IllegalArgumentException.class)
                .satisfies(e -> assertThat(String.valueOf(e.getMessage()))
                        .doesNotContain(String.valueOf(latitude))
                        .doesNotContain(String.valueOf(longitude)));
    }
}
