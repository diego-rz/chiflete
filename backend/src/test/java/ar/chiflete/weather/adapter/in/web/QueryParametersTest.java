package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Codificación y formato de los parámetros de consulta en crudo (005, FR-023, FR-024, FR-079). Que las
 * cuatro operaciones los rechazan con 400 por HTTP real lo comprueba {@code UnexpectedRequestsContractTest}.
 */
class QueryParametersTest {

    private static final String WEATHER = "/api/v1/current-weather";
    private static final String CITIES = "/api/v1/cities";

    @Test
    @DisplayName("Decodifica nombres y valores: %XX en UTF-8 y el + como espacio (005, FR-079)")
    void decodesNamesAndValues() {
        assertThat(QueryParameters.decode("query=C%C3%B3rdoba&x=a+b&%7E=%2B&solo&vacio="))
                .containsEntry("query", List.of("Córdoba"))
                .containsEntry("x", List.of("a b"))
                .containsEntry("~", List.of("+"))
                .containsEntry("solo", List.of(""))
                .containsEntry("vacio", List.of(""));
    }

    @Test
    @DisplayName("Una consulta ausente o vacía no tiene parámetros y los segmentos vacíos se ignoran (005, FR-079)")
    void anAbsentOrEmptyQueryHasNoParameters() {
        assertThat(QueryParameters.decode(null)).isEmpty();
        assertThat(QueryParameters.decode("")).isEmpty();
        assertThat(QueryParameters.decode("&&")).isEmpty();
        assertThat(QueryParameters.decode("a=1&&b=2")).containsOnlyKeys("a", "b");
    }

    @Test
    @DisplayName("Un nombre o valor repetido conserva todos sus valores (005, FR-023)")
    void repeatedParametersKeepEveryValue() {
        assertThat(QueryParameters.decode("a=1&a=2").get("a")).containsExactly("1", "2");
    }

    @ParameterizedTest(name = "{0}: codificación no válida (005, FR-079)")
    @ValueSource(strings = {"x=%", "x=%A", "x=%ZZ", "x=%G1", "x=%1", "x=1%", "%ZZ=1", "x=%C3%28", "x=%FF", "x=%C0%AF",
            "x=%ED%A0%80", "x=%80", "x=%E0%80%80", "x=%F8%88%80%80%80", "x=ñ",
            "x=%１１"})
    void anInvalidEncodingIsRejected(String query) {
        assertThatIllegalArgumentException().isThrownBy(() -> QueryParameters.decode(query));
    }

    @Test
    @DisplayName("Los dígitos hexadecimales son solo los de ASCII: los de otros alfabetos no valen (005, FR-079)")
    void onlyAsciiHexDigitsCount() {
        assertThatIllegalArgumentException().isThrownBy(() -> QueryParameters.decode("x=%１１"));
        assertThat(QueryParameters.decode("x=%61%4a%6A")).containsEntry("x", List.of("aJj"));
    }

    @ParameterizedTest(name = "{0}: coordenada válida (005, FR-023)")
    @ValueSource(strings = {"0", "-0", "1.5", "-31.4135", "%2B1.5", "%2B64", "00", "90", "99999999999999999999",
            "0.0000001"})
    void aValidCoordinatePasses(String value) {
        assertThatNoException().isThrownBy(
                () -> QueryParameters.validate(WEATHER, "latitude=" + value + "&longitude=" + value));
    }

    @ParameterizedTest(name = "{0}: coordenada no válida (005, FR-023)")
    @ValueSource(strings = {"", "1e1", "1E+1", "1.5e1", "+1.5", "%201.5", "1.5%20", "1%202", "1.5d", "0x10", "NaN",
            "Infinity", ".5", "5.", ".", "-.5", "-", "%2B", "--1", "1.2.3", "1,5", "1_0", "abc", "%2B%2B1", "%0A1",
            "1%0A", "١"})
    void anInvalidCoordinateIsRejected(String value) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate(WEATHER, "latitude=" + value + "&longitude=0"));
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate("/api/v1/daily-forecast", "latitude=0&longitude=" + value));
    }

    @Test
    @DisplayName("Una coordenada ausente no es cosa del formato: la rechaza la operación (005, FR-023)")
    void anAbsentCoordinateIsLeftToTheOperation() {
        assertThatNoException().isThrownBy(() -> QueryParameters.validate(WEATHER, "latitude=1"));
        assertThatNoException().isThrownBy(() -> QueryParameters.validate(WEATHER, null));
    }

    @ParameterizedTest(name = "offset={0}: entero válido (005, FR-024)")
    @ValueSource(strings = {"0", "5", "99", "007"})
    void aValidOffsetPasses(String value) {
        assertThatNoException().isThrownBy(() -> QueryParameters.validate(CITIES, "query=cordoba&offset=" + value));
        assertThatNoException().isThrownBy(() -> QueryParameters.validate(CITIES, "query=cordoba&limit=" + value));
    }

    @ParameterizedTest(name = "offset={0}: entero no válido (005, FR-024)")
    @ValueSource(strings = {"", "-1", "-0", "+1", "%2B1", "1.5", "1e1", "0x1", "abc", "%201", "1%20", "%2B%2B1", "١"})
    void anInvalidOffsetIsRejected(String value) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate(CITIES, "query=cordoba&offset=" + value));
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate(CITIES, "query=cordoba&limit=" + value));
    }

    @Test
    @DisplayName("Con un parámetro repetido, todos sus valores deben cumplir el formato (005, FR-023)")
    void everyRepeatedValueMustMatch() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate(WEATHER, "latitude=1&latitude=1e1&longitude=0"));
    }

    @Test
    @DisplayName("Los parámetros que la operación no usa solo se comprueban en su codificación (005, FR-079)")
    void unusedParametersOnlyNeedAValidEncoding() {
        assertThatNoException().isThrownBy(() -> QueryParameters.validate(WEATHER, "latitude=1&longitude=2&x=1e1&y="));
        assertThatIllegalArgumentException().isThrownBy(
                () -> QueryParameters.validate(WEATHER, "latitude=1&longitude=2&x=%ZZ"));
    }

    @Test
    @DisplayName("El mensaje del fallo nunca repite lo recibido (005, FR-053)")
    void theFailureNeverRepeatsWhatWasReceived() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> QueryParameters.validate(CITIES, "query=Zqxwvtext&offset=Zqxwvtext"))
                .satisfies(error -> assertThat(String.valueOf(error.getMessage())).doesNotContain("Zqxwvtext"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> QueryParameters.decode("Zqxwvtext=%ZZ"))
                .satisfies(error -> assertThat(String.valueOf(error.getMessage())).doesNotContain("Zqxwvtext"));
    }
}
