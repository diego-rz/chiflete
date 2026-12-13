package ar.chiflete.weather.config;

import java.time.Clock;
import java.util.Map;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ar.chiflete.weather.adapter.out.metrics.MicrometerUsageMetrics;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.application.service.ProviderGate;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Conecta los topes y las métricas de uso de los proveedores (005, ADR 0005). Hay un solo
 * {@link ProviderGate}: todas las operaciones comparten el consumo de cada proveedor.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LimitsProperties.class)
public class LimitsConfig {

    @Bean
    ProviderGate providerGate(LimitsProperties limits, Clock clock) {
        return new ProviderGate(Map.of(
                Provider.OPEN_METEO, limits.openMeteo().toLimits(),
                Provider.GEONAMES, limits.geonames().toLimits()), clock);
    }

    @Bean
    UsageMetrics usageMetrics(MeterRegistry registry) {
        return new MicrometerUsageMetrics(registry);
    }
}
