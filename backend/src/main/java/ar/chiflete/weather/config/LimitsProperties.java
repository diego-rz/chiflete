package ar.chiflete.weather.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import ar.chiflete.weather.application.service.ProviderLimits;
import ar.chiflete.weather.application.service.ProviderLimits.Limit;

/**
 * Topes de uso de los proveedores (005, FR-003, FR-004, research R4): {@code chiflete.limits.*}, con los
 * valores por defecto de {@code application.yaml} y sus variables de entorno. Un valor que no sea
 * un entero positivo detiene el arranque y el mensaje nombra la propiedad.
 *
 * <p>Los valores se leen como {@link Integer}, sin {@code @DefaultValue}: un valor vacío llega como
 * {@code null} y se rechaza aquí en lugar de sustituirse en silencio por uno por defecto. Con un
 * texto que no es un número, el propio enlace de Spring informa la propiedad.
 */
@ConfigurationProperties("chiflete.limits")
public record LimitsProperties(OpenMeteo openMeteo, GeoNames geonames) {

    /** Llamadas a Open-Meteo por minuto, hora y día. */
    public record OpenMeteo(Integer perMinute, Integer perHour, Integer perDay) {

        public OpenMeteo {
            require("chiflete.limits.open-meteo.per-minute", perMinute);
            require("chiflete.limits.open-meteo.per-hour", perHour);
            require("chiflete.limits.open-meteo.per-day", perDay);
        }

        ProviderLimits toLimits() {
            return new ProviderLimits(List.of(
                    new Limit(Duration.ofMinutes(1), perMinute),
                    new Limit(Duration.ofHours(1), perHour),
                    new Limit(Duration.ofHours(24), perDay)));
        }
    }

    /** Créditos de GeoNames por hora y día (3 por identificación). */
    public record GeoNames(Integer perHour, Integer perDay) {

        public GeoNames {
            require("chiflete.limits.geonames.per-hour", perHour);
            require("chiflete.limits.geonames.per-day", perDay);
        }

        ProviderLimits toLimits() {
            return new ProviderLimits(List.of(
                    new Limit(Duration.ofHours(1), perHour),
                    new Limit(Duration.ofHours(24), perDay)));
        }
    }

    private static void require(String property, Integer value) {
        if (value == null || value <= 0) {
            // Sin el valor: solo la propiedad que hay que corregir.
            throw new IllegalArgumentException(property + " must be a positive integer");
        }
    }
}
