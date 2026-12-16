package ar.chiflete.weather.config;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.adapter.out.openmeteo.OpenMeteoCityCatalog;
import ar.chiflete.weather.adapter.out.openmeteo.OpenMeteoDailyForecastProvider;
import ar.chiflete.weather.adapter.out.openmeteo.OpenMeteoWeatherProvider;
import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.DailyForecastProvider;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.application.port.out.WeatherProvider;
import ar.chiflete.weather.application.service.GetCurrentWeatherService;
import ar.chiflete.weather.application.service.GetDailyForecastService;
import ar.chiflete.weather.application.service.ProviderGate;
import ar.chiflete.weather.application.service.RecentResponses;
import ar.chiflete.weather.application.service.SearchCitiesService;
import ar.chiflete.weather.domain.ObservedForecast;
import ar.chiflete.weather.domain.WeatherObservation;

/**
 * Conecta los puertos con Open-Meteo. Los clientes salen del {@link RestClient.Builder}
 * autoconfigurado, así que heredan los plazos de {@code spring.http.clients.*} y registran las
 * métricas {@code http.client.requests}. El dominio y los casos de uso no conocen Spring.
 */
@Configuration(proxyBeanMethods = false)
public class OpenMeteoConfig {

    @Bean
    CityCatalog cityCatalog(RestClient.Builder builder,
            @Value("${chiflete.open-meteo.geocoding-url}") String geocodingUrl) {
        // La consulta por id (002) usa los tiempos cortos de nearest-city (research R5).
        return new OpenMeteoCityCatalog(builder.clone().baseUrl(geocodingUrl).build(),
                GeoNamesConfig.shortTimeoutClient(builder, geocodingUrl));
    }

    @Bean
    WeatherProvider weatherProvider(RestClient.Builder builder,
            @Value("${chiflete.open-meteo.forecast-url}") String forecastUrl) {
        return new OpenMeteoWeatherProvider(builder.clone().baseUrl(forecastUrl).build());
    }

    /** Pronóstico diario (004): misma API y mismos plazos que el clima actual (research R11). */
    @Bean
    DailyForecastProvider dailyForecastProvider(RestClient.Builder builder,
            @Value("${chiflete.open-meteo.forecast-url}") String forecastUrl) {
        return new OpenMeteoDailyForecastProvider(builder.clone().baseUrl(forecastUrl).build());
    }

    @Bean
    SearchCities searchCities(CityCatalog cityCatalog, ProviderGate gate, UsageMetrics metrics) {
        return new SearchCitiesService(cityCatalog, gate, metrics);
    }

    @Bean
    GetCurrentWeather getCurrentWeather(WeatherProvider weatherProvider, Clock clock, ProviderGate gate,
            UsageMetrics metrics, RecentResponses<WeatherObservation> recent) {
        return new GetCurrentWeatherService(weatherProvider, clock, gate, metrics, recent);
    }

    @Bean
    GetDailyForecast getDailyForecast(DailyForecastProvider dailyForecastProvider, Clock clock, ProviderGate gate,
            UsageMetrics metrics, RecentResponses<ObservedForecast> recent) {
        return new GetDailyForecastService(dailyForecastProvider, clock, gate, metrics, recent);
    }
}
