package ar.chiflete.weather.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;

import ar.chiflete.weather.ChifleteApplication;
import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.support.MutableClockConfiguration;
import ar.chiflete.weather.support.SimulatedProviders;

/**
 * Los topes tienen los valores por defecto de la especificación, se cambian con sus variables y una
 * configuración que no sea un entero positivo impide arrancar nombrando la propiedad (005, FR-003,
 * FR-004).
 *
 * <p>Arranca la aplicación completa (sin servidor web) con {@code application.yaml}, así que las
 * variables de entorno se resuelven como en la ejecución real. Los valores efectivos se observan por
 * lo que hacen: cuántas peticiones atiende cada caso de uso, con el reloj quieto, antes de rechazar
 * con {@code ProviderBusyException}. Los proveedores son simulados y locales.
 */
class LimitsConfigurationTest {

    private static final String HUGE = "1000000";

    private static final String OPEN_METEO_PER_MINUTE = "chiflete.limits.open-meteo.per-minute";
    private static final String OPEN_METEO_PER_HOUR = "chiflete.limits.open-meteo.per-hour";
    private static final String OPEN_METEO_PER_DAY = "chiflete.limits.open-meteo.per-day";
    private static final String GEONAMES_PER_HOUR = "chiflete.limits.geonames.per-hour";
    private static final String GEONAMES_PER_DAY = "chiflete.limits.geonames.per-day";

    private static final String VAR_OPEN_METEO_PER_MINUTE = "OPEN_METEO_LIMIT_PER_MINUTE";
    private static final String VAR_OPEN_METEO_PER_HOUR = "OPEN_METEO_LIMIT_PER_HOUR";
    private static final String VAR_OPEN_METEO_PER_DAY = "OPEN_METEO_LIMIT_PER_DAY";
    private static final String VAR_GEONAMES_PER_HOUR = "GEONAMES_LIMIT_PER_HOUR";
    private static final String VAR_GEONAMES_PER_DAY = "GEONAMES_LIMIT_PER_DAY";

    private static SimulatedProviders providers;

    @BeforeAll
    static void startProviders() {
        providers = new SimulatedProviders();
    }

    @AfterAll
    static void stopProviders() {
        providers.close();
    }

    /** El contexto de la aplicación sin escanear las clases de prueba (ver {@link IgnoreTestClasses}). */
    private static ApplicationContextRunner runner(String... variables) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withBean("ignoreTestClasses", TypeExcludeFilter.class, IgnoreTestClasses::new)
                .withUserConfiguration(ChifleteApplication.class, MutableClockConfiguration.class)
                .withPropertyValues(
                        "chiflete.open-meteo.geocoding-url=" + providers.url(),
                        "chiflete.open-meteo.forecast-url=" + providers.url(),
                        "chiflete.geonames.url=" + providers.url(),
                        "chiflete.geonames.username=usuario-de-prueba")
                .withPropertyValues(variables);
    }

    // ---- Valores por defecto (FR-003) ----

    @Test
    @DisplayName("Open-Meteo: 480 llamadas por minuto por defecto (005, FR-003)")
    void openMeteoMinuteLimitDefaultsTo480() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            // El reloj no avanza: todas las peticiones caen en el mismo minuto.
            assertThat(searchesServedBeforeBusy(context, 481)).as("(005, FR-003) llamadas por minuto").isEqualTo(480);
        });
    }

    @Test
    @DisplayName("Open-Meteo: 4 000 llamadas por hora por defecto (005, FR-003)")
    void openMeteoHourLimitDefaultsTo4000() {
        runner(VAR_OPEN_METEO_PER_MINUTE + "=" + HUGE).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(searchesServedBeforeBusy(context, 4001)).as("(005, FR-003) llamadas por hora")
                    .isEqualTo(4000);
        });
    }

    @Test
    @DisplayName("Open-Meteo: 8 000 llamadas por día por defecto (005, FR-003)")
    void openMeteoDayLimitDefaultsTo8000() {
        runner(VAR_OPEN_METEO_PER_MINUTE + "=" + HUGE, VAR_OPEN_METEO_PER_HOUR + "=" + HUGE).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(searchesServedBeforeBusy(context, 8001)).as("(005, FR-003) llamadas por día")
                    .isEqualTo(8000);
        });
    }

    @Test
    @DisplayName("GeoNames: 800 créditos por hora por defecto (005, FR-003)")
    void geoNamesHourLimitDefaultsTo800Credits() {
        runner(openMeteoUnlimited(), VAR_GEONAMES_PER_DAY + "=" + HUGE).run(context -> {
            assertThat(context).hasNotFailed();
            // 3 créditos por identificación: 800 créditos son 266 identificaciones (798).
            assertThat(locationsServedBeforeBusy(context, 267)).as("(005, FR-003) identificaciones por hora")
                    .isEqualTo(266);
        });
    }

    @Test
    @DisplayName("GeoNames: 8 000 créditos por día por defecto (005, FR-003)")
    void geoNamesDayLimitDefaultsTo8000Credits() {
        runner(openMeteoUnlimited(), VAR_GEONAMES_PER_HOUR + "=" + HUGE).run(context -> {
            assertThat(context).hasNotFailed();
            // 8 000 créditos son 2 666 identificaciones (7 998).
            assertThat(locationsServedBeforeBusy(context, 2667)).as("(005, FR-003) identificaciones por día")
                    .isEqualTo(2666);
        });
    }

    // ---- Cada tope se cambia con su variable (FR-003) ----

    @Test
    @DisplayName("OPEN_METEO_LIMIT_PER_MINUTE cambia el tope por minuto (005, FR-003)")
    void openMeteoMinuteLimitCanBeChangedWithItsVariable() {
        runner(VAR_OPEN_METEO_PER_MINUTE + "=7").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(searchesServedBeforeBusy(context, 8)).as("(005, FR-003) " + VAR_OPEN_METEO_PER_MINUTE)
                    .isEqualTo(7);
        });
    }

    @Test
    @DisplayName("OPEN_METEO_LIMIT_PER_HOUR cambia el tope por hora (005, FR-003)")
    void openMeteoHourLimitCanBeChangedWithItsVariable() {
        runner(VAR_OPEN_METEO_PER_MINUTE + "=" + HUGE, VAR_OPEN_METEO_PER_HOUR + "=9").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(searchesServedBeforeBusy(context, 10)).as("(005, FR-003) " + VAR_OPEN_METEO_PER_HOUR)
                    .isEqualTo(9);
        });
    }

    @Test
    @DisplayName("OPEN_METEO_LIMIT_PER_DAY cambia el tope por día (005, FR-003)")
    void openMeteoDayLimitCanBeChangedWithItsVariable() {
        runner(VAR_OPEN_METEO_PER_MINUTE + "=" + HUGE, VAR_OPEN_METEO_PER_HOUR + "=" + HUGE,
                VAR_OPEN_METEO_PER_DAY + "=11").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(searchesServedBeforeBusy(context, 12)).as("(005, FR-003) " + VAR_OPEN_METEO_PER_DAY)
                    .isEqualTo(11);
        });
    }

    @Test
    @DisplayName("GEONAMES_LIMIT_PER_HOUR cambia el tope por hora (005, FR-003)")
    void geoNamesHourLimitCanBeChangedWithItsVariable() {
        // 6 créditos = 2 identificaciones.
        runner(openMeteoUnlimited(), VAR_GEONAMES_PER_HOUR + "=6", VAR_GEONAMES_PER_DAY + "=" + HUGE)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(locationsServedBeforeBusy(context, 3)).as("(005, FR-003) " + VAR_GEONAMES_PER_HOUR)
                            .isEqualTo(2);
                });
    }

    @Test
    @DisplayName("GEONAMES_LIMIT_PER_DAY cambia el tope por día (005, FR-003)")
    void geoNamesDayLimitCanBeChangedWithItsVariable() {
        // 9 créditos = 3 identificaciones.
        runner(openMeteoUnlimited(), VAR_GEONAMES_PER_HOUR + "=" + HUGE, VAR_GEONAMES_PER_DAY + "=9")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(locationsServedBeforeBusy(context, 4)).as("(005, FR-003) " + VAR_GEONAMES_PER_DAY)
                            .isEqualTo(3);
                });
    }

    // ---- Un tope que no es un entero positivo impide arrancar (FR-004) ----

    static Stream<Arguments> invalidLimits() {
        List<Arguments> cases = new ArrayList<>();
        String[][] limits = {
                {VAR_OPEN_METEO_PER_MINUTE, OPEN_METEO_PER_MINUTE},
                {VAR_OPEN_METEO_PER_HOUR, OPEN_METEO_PER_HOUR},
                {VAR_OPEN_METEO_PER_DAY, OPEN_METEO_PER_DAY},
                {VAR_GEONAMES_PER_HOUR, GEONAMES_PER_HOUR},
                {VAR_GEONAMES_PER_DAY, GEONAMES_PER_DAY}};
        // Cero, negativo, vacío, decimal y texto (y un número seguido de texto).
        String[] invalidValues = {"0", "-1", "", "1.5", "abc", "480x"};
        for (String[] limit : limits) {
            for (String value : invalidValues) {
                cases.add(Arguments.of(limit[0], limit[1], value));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}=''{2}'' no arranca")
    @MethodSource("invalidLimits")
    @DisplayName("Un tope que no es un entero positivo impide arrancar y el mensaje nombra la propiedad (005, FR-004)")
    void aLimitThatIsNotAPositiveIntegerStopsTheStartupNamingTheProperty(String variable, String property,
            String value) {
        runner(variable + "=" + value).run(context -> {
            assertThat(context).as("(005, FR-004) con %s='%s' el servicio no debe arrancar", variable, value)
                    .hasFailed();
            assertThat(causeMessages(context.getStartupFailure()))
                    .as("(005, FR-004) el mensaje debe nombrar la propiedad que hay que corregir")
                    .contains(property);
        });
    }

    // ---- Apoyo ----

    /** Open-Meteo no limita: las identificaciones de GeoNames también llaman a Open-Meteo (research R1). */
    private static String openMeteoUnlimited() {
        return VAR_OPEN_METEO_PER_MINUTE + "=" + HUGE;
    }

    private static int searchesServedBeforeBusy(ConfigurableApplicationContext context, int attempts) {
        SearchCities search = context.getBean(SearchCities.class);
        return servedBeforeBusy(() -> search.search("cordoba", 0, 10), attempts);
    }

    private static int locationsServedBeforeBusy(ConfigurableApplicationContext context, int attempts) {
        FindNearestCity nearest = context.getBean(FindNearestCity.class);
        return servedBeforeBusy(() -> nearest.find(-31.42, -64.18), attempts);
    }

    /**
     * Cuántas veces atiende la operación antes de rechazar por saturación. Devuelve {@code attempts}
     * si nunca rechaza. Cualquier otro fallo es un error de la prueba, no un rechazo.
     */
    private static int servedBeforeBusy(Supplier<?> operation, int attempts) {
        for (int served = 0; served < attempts; served++) {
            try {
                operation.get();
            } catch (RuntimeException e) {
                assertThat(e.getClass().getSimpleName())
                        .as("el único rechazo esperado es el de saturación (llamada %d)", served + 1)
                        .isEqualTo("ProviderBusyException");
                return served;
            }
        }
        return attempts;
    }

    private static String causeMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            messages.append(t.getMessage()).append('\n');
        }
        return messages.toString();
    }

    /**
     * Sin el contexto de pruebas de Spring, el escaneo de componentes de la aplicación encontraría
     * las configuraciones y controladores que declaran otras pruebas. Esto las descarta por su
     * ubicación.
     */
    static final class IgnoreTestClasses extends TypeExcludeFilter {

        @Override
        public boolean match(MetadataReader reader, MetadataReaderFactory factory) throws IOException {
            return reader.getResource().getURL().getPath().contains("/test-classes/");
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof IgnoreTestClasses;
        }

        @Override
        public int hashCode() {
            return IgnoreTestClasses.class.hashCode();
        }
    }
}
