package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Reparto de los códigos WMO en las 8 categorías (003, FR-003, FR-004, research R3). */
class WeatherConditionTest {

    static Stream<Arguments> knownCodes() {
        return Stream.of(
                codes(WeatherCondition.CLEAR, 0, 1),
                codes(WeatherCondition.PARTLY_CLOUDY, 2),
                codes(WeatherCondition.CLOUDY, 3),
                codes(WeatherCondition.FOG, 45, 48),
                codes(WeatherCondition.DRIZZLE, 51, 53, 55, 56, 57),
                codes(WeatherCondition.RAIN, 61, 63, 65, 66, 67, 80, 81, 82),
                codes(WeatherCondition.SNOW, 71, 73, 75, 77, 85, 86),
                codes(WeatherCondition.THUNDERSTORM, 95, 96, 99))
                .flatMap(stream -> stream);
    }

    private static Stream<Arguments> codes(WeatherCondition condition, int... codes) {
        return IntStream.of(codes).mapToObj(code -> Arguments.of(code, condition));
    }

    @ParameterizedTest(name = "WMO {0} → {1}")
    @MethodSource("knownCodes")
    void classifiesEveryKnownCode(int code, WeatherCondition expected) {
        assertThat(WeatherCondition.fromWmoCode(code)).contains(expected);
    }

    @ParameterizedTest(name = "WMO {0} → sin condición")
    @ValueSource(ints = {-1, 4, 44, 50, 52, 60, 100})
    void unknownCodesHaveNoCondition(int code) {
        assertThat(WeatherCondition.fromWmoCode(code)).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    void missingCodeHasNoCondition(Integer code) {
        assertThat(WeatherCondition.fromWmoCode(code)).isEmpty();
    }
}
