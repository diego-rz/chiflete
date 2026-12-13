package ar.chiflete.weather.config;

import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import ar.chiflete.weather.adapter.in.web.RequestGuardFilter;
import ar.chiflete.weather.adapter.in.web.RequestLimits;
import ar.chiflete.weather.adapter.in.web.api.CitiesApi;
import ar.chiflete.weather.adapter.in.web.api.WeatherApi;

/**
 * Registra lo propio de la capa web que Spring no activa solo (005, research R8 y R9): el filtro de
 * entrada, que decide qué rutas y métodos se publican, y el interceptor que acota el contenido y
 * comprueba los parámetros de consulta de las operaciones de la API.
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    private final RequestLimits requestLimits;

    WebConfig(RequestLimits requestLimits) {
        this.requestLimits = requestLimits;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(requestLimits).addPathPatterns(
                CitiesApi.PATH_SEARCH_CITIES,
                CitiesApi.PATH_FIND_NEAREST_CITY,
                WeatherApi.PATH_GET_CURRENT_WEATHER,
                WeatherApi.PATH_GET_DAILY_FORECAST);
    }

    /**
     * El filtro va delante de todos los de Spring que miran el contenido (el de formularios, que lee los
     * de PUT, PATCH y DELETE, está en -9900): un contenido que la ruta no acepta no se lee.
     */
    @Bean
    FilterRegistrationBean<RequestGuardFilter> requestGuardFilter() {
        FilterRegistrationBean<RequestGuardFilter> registration = new FilterRegistrationBean<>(
                RequestGuardFilter.forApi());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    /**
     * TRACE llega al filtro de entrada, que lo responde: con el valor por omisión, el contenedor lo
     * rechazaría con su propia página de error y antes de decidir si la ruta existe (FR-027, FR-080).
     */
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> allowTrace() {
        return factory -> factory.addConnectorCustomizers(connector -> connector.setAllowTrace(true));
    }
}
