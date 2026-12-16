package ar.chiflete.weather.config;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.adapter.out.geonames.GeoNamesNearbyPlaceFinder;
import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.application.service.FindNearestCityService;
import ar.chiflete.weather.application.service.ProviderGate;

/**
 * Geocodificación inversa de la funcionalidad 002 (ADR 0002). El endpoint nearest-city hace dos
 * llamadas en serie (GeoNames y Open-Meteo), así que sus clientes usan tiempos propios más cortos
 * que los globales de {@code spring.http.clients.*} (research R5). Con el cliente del JDK, el
 * tiempo de conexión incluye el TLS (~0,8 s con Open-Meteo en la primera conexión) y el de lectura
 * es el tope de TODA la petición, conexión incluida (verificado el 2026-11-22). Por eso: 1,5 s de
 * conexión y 2 s de tope por llamada, 4 s como mucho entre las dos, por debajo de los 5 s del
 * frontend. Con la conexión reutilizada, cada llamada tarda ~0,25 s. Se clonan del {@link RestClient.Builder} autoconfigurado para conservar las métricas
 * {@code http.client.requests}.
 */
@Configuration(proxyBeanMethods = false)
public class GeoNamesConfig {

    private static final Logger log = LoggerFactory.getLogger(GeoNamesConfig.class);

    static final Duration CONNECT_TIMEOUT = Duration.ofMillis(1500);
    /** Tope de la petición completa (en el cliente del JDK, incluye conexión y TLS). */
    static final Duration READ_TIMEOUT = Duration.ofSeconds(2);

    /** Cliente con los tiempos cortos de nearest-city, para la URL dada. */
    static RestClient shortTimeoutClient(RestClient.Builder builder, String baseUrl) {
        return builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.detect()
                        .build(HttpClientSettings.defaults().withTimeouts(CONNECT_TIMEOUT, READ_TIMEOUT)))
                .build();
    }

    @Bean
    NearbyPlaceFinder nearbyPlaceFinder(RestClient.Builder builder,
            @Value("${chiflete.geonames.url}") String url,
            @Value("${chiflete.geonames.username:}") String username) {
        if (username.isBlank()) {
            // Sin el valor: es una credencial (Principio IV).
            log.atWarn().log("GeoNames username not configured: nearest-city will respond 502");
        }
        return new GeoNamesNearbyPlaceFinder(shortTimeoutClient(builder, url), username);
    }

    @Bean
    FindNearestCity findNearestCity(NearbyPlaceFinder nearbyPlaceFinder, CityCatalog cityCatalog, ProviderGate gate,
            UsageMetrics metrics) {
        return new FindNearestCityService(nearbyPlaceFinder, cityCatalog, gate, metrics);
    }
}
