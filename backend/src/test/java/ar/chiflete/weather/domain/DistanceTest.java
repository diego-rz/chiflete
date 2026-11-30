package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Distancia de haversine en km con 1 decimal (research R3, FR-011a). */
class DistanceTest {

    private static final double CORDOBA_LAT = -31.40648;
    private static final double CORDOBA_LON = -64.18853;

    @Test
    void fromRoundedUserLocationToCordoba() {
        // Coincide con la distancia que informa GeoNames para el mismo punto (nearby-cordoba.json).
        assertThat(Distance.kilometers(-31.42, -64.18, CORDOBA_LAT, CORDOBA_LON)).isEqualTo(1.7);
    }

    @Test
    void fromCordobaToBuenosAires() {
        assertThat(Distance.kilometers(CORDOBA_LAT, CORDOBA_LON, -34.61315, -58.37723)).isEqualTo(648.5);
    }

    @Test
    void samePointIsZero() {
        assertThat(Distance.kilometers(CORDOBA_LAT, CORDOBA_LON, CORDOBA_LAT, CORDOBA_LON)).isEqualTo(0.0);
    }

    @Test
    void isSymmetric() {
        assertThat(Distance.kilometers(-34.61315, -58.37723, CORDOBA_LAT, CORDOBA_LON))
                .isEqualTo(Distance.kilometers(CORDOBA_LAT, CORDOBA_LON, -34.61315, -58.37723));
    }
}
