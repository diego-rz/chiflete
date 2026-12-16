package ar.chiflete.weather.support;

import java.time.Instant;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Sustituye el {@code Clock} de la aplicación por un {@link MutableClock}. Se usa con
 * {@code @Import(MutableClockConfiguration.class)}; la prueba inyecta el {@code MutableClock} por tipo.
 * Es el mismo mecanismo que usa el resto de la aplicación: el {@code Clock} que se inyecta
 * (research R1).
 */
@TestConfiguration(proxyBeanMethods = false)
public class MutableClockConfiguration {

    /** Instante inicial arbitrario; solo importa que las pruebas lo avancen desde aquí. */
    public static final Instant START = Instant.parse("2026-12-13T12:00:00Z");

    @Bean
    @Primary
    MutableClock mutableClock() {
        return new MutableClock(START);
    }
}
