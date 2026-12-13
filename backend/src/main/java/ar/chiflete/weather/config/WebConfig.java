package ar.chiflete.weather.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import ar.chiflete.weather.adapter.in.web.RequestLimits;
import ar.chiflete.weather.adapter.in.web.api.CitiesApi;

/**
 * Registra lo propio de la capa web que Spring no activa solo (005, research R8): el límite de
 * contenido, que solo aplica a la operación de ubicación, la única que acepta contenido.
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    private final RequestLimits requestLimits;

    WebConfig(RequestLimits requestLimits) {
        this.requestLimits = requestLimits;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(requestLimits).addPathPatterns(CitiesApi.PATH_FIND_NEAREST_CITY);
    }
}
