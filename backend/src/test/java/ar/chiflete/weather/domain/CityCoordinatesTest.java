package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** La clave de las respuestas guardadas compara por valor numérico exacto (005, FR-060). */
class CityCoordinatesTest {

    @Test
    void negativeZeroIsNormalizedToZero() {
        CityCoordinates negative = new CityCoordinates(-0.0, -0.0);
        CityCoordinates positive = new CityCoordinates(0.0, 0.0);

        assertThat(negative).isEqualTo(positive).hasSameHashCodeAs(positive);
        assertThat(1 / negative.latitude()).as("el signo se perdió").isPositive();
        assertThat(1 / negative.longitude()).isPositive();
    }

    @Test
    void differentWritingsOfTheSameNumberAreEqual() {
        assertThat(new CityCoordinates(1, 2)).isEqualTo(new CityCoordinates(1.0, 2.00))
                .hasSameHashCodeAs(new CityCoordinates(+1.0, +2.0));
    }

    @Test
    void aMinimalDifferenceOrADifferentOrderIsAnotherCity() {
        CityCoordinates base = new CityCoordinates(12, 23);

        assertThat(new CityCoordinates(Math.nextUp(12.0), 23)).isNotEqualTo(base);
        assertThat(new CityCoordinates(12, Math.nextUp(23.0))).isNotEqualTo(base);
        assertThat(new CityCoordinates(-12, 23)).isNotEqualTo(base);
        assertThat(new CityCoordinates(23, 12)).isNotEqualTo(base);
    }

    @Test
    void otherValuesAreKeptAsTheyAre() {
        CityCoordinates city = new CityCoordinates(-31.4135, -64.18105);

        assertThat(city.latitude()).isEqualTo(-31.4135);
        assertThat(city.longitude()).isEqualTo(-64.18105);
    }
}
