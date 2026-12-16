package ar.chiflete.weather.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ar.chiflete.weather.application.service.RecentResponses;
import ar.chiflete.weather.domain.ObservedForecast;
import ar.chiflete.weather.domain.WeatherObservation;

/**
 * Las respuestas guardadas en memoria del clima y del pronóstico (005, US8, research R5): una instancia
 * por tipo de dato, con 5 minutos de vigencia y 1 000 respuestas como máximo. Nada se persiste: al
 * reiniciar el backend se pierden.
 */
@Configuration(proxyBeanMethods = false)
public class RecentResponsesConfig {

    @Bean
    RecentResponses<WeatherObservation> recentWeather(Clock clock) {
        return new RecentResponses<>(clock);
    }

    @Bean
    RecentResponses<ObservedForecast> recentForecasts(Clock clock) {
        return new RecentResponses<>(clock);
    }
}
