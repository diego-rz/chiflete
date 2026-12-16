package ar.chiflete.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * La posición de inicio de la búsqueda va de 0 a 99 y se comprueba antes de sumarla a la cantidad
 * (005, FR-024): con valores enormes la suma desbordaría y parecería válida.
 */
class CitySearchQueryTest {

    @ParameterizedTest(name = "posición de inicio {0}: se rechaza (005, FR-024)")
    @ValueSource(ints = {-1, 100, 101, 1_000, Integer.MAX_VALUE, Integer.MAX_VALUE - 1, Integer.MAX_VALUE - 5,
            Integer.MIN_VALUE})
    void anOffsetOutOfRangeIsRejected(int offset) {
        assertThatIllegalArgumentException().isThrownBy(() -> CitySearchQuery.of("cordoba", offset, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> CitySearchQuery.of("cordoba", offset, 1));
    }

    @Test
    @DisplayName("Una posición de inicio enorme con una cantidad que desbordaría la suma se rechaza (005, FR-024)")
    void anOffsetThatWouldOverflowTheSumIsRejected() {
        int offset = Integer.MAX_VALUE - 3;

        assertThat(offset + 20).as("la suma desborda y queda negativa").isNegative();
        assertThatIllegalArgumentException().isThrownBy(() -> CitySearchQuery.of("cordoba", offset, 20));
    }

    @ParameterizedTest(name = "posición de inicio {0}: se acepta (005, FR-024)")
    @ValueSource(ints = {0, 1, 50, 95, 99})
    void anOffsetInRangeIsAccepted(int offset) {
        // Con cantidad 1 el límite del proveedor (100) no se pasa nunca.
        assertThat(CitySearchQuery.of("cordoba", offset, 1).offset()).isEqualTo(offset);
    }

    @Test
    @DisplayName("El último de los 100 resultados del proveedor se alcanza con posición 99 y cantidad 1 (005, FR-024)")
    void theLastProviderResultIsReachable() {
        assertThat(CitySearchQuery.of("cordoba", 99, 1).providerCount()).isEqualTo(SearchPage.PROVIDER_MAX_RESULTS);
    }

    @Test
    @DisplayName("Dentro del rango, posición y cantidad que pasan de 100 resultados se siguen rechazando")
    void offsetPlusLimitStillCannotPassTheProviderLimit() {
        assertThatIllegalArgumentException().isThrownBy(() -> CitySearchQuery.of("cordoba", 99, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> CitySearchQuery.of("cordoba", 96, 5));
        assertThat(CitySearchQuery.of("cordoba", 95, 5).limit()).isEqualTo(5);
    }
}
