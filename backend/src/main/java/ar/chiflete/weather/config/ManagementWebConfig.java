package ar.chiflete.weather.config;

import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

import ar.chiflete.weather.adapter.in.web.RequestGuardFilter;

/**
 * Lo propio del acceso de operación (005, FR-040 a FR-042, research R11): salud y métricas se sirven por
 * un puerto aparte ({@code management.server.port}), que es otro contexto web y al que no llegan ni los
 * filtros ni el conector de la aplicación. Lo mismo que {@link WebConfig} hace para la API se repite aquí
 * para ese contexto.
 *
 * <p>No lleva {@code @Configuration} a propósito: la registra Spring Boot solo en el contexto de
 * operación, mediante {@code META-INF/spring/org.springframework.boot.actuate.autoconfigure.web
 * .ManagementContextConfiguration.imports}; con la anotación, el escaneo de la aplicación la registraría
 * también en el de la API.
 */
public class ManagementWebConfig {

    /**
     * El filtro va delante de cualquier otro: solo salud y métricas, solo de lectura, y el contenido que
     * se declare no se lee ni se espera (FR-081).
     */
    @Bean
    FilterRegistrationBean<RequestGuardFilter> operationsGuardFilter() {
        FilterRegistrationBean<RequestGuardFilter> registration = new FilterRegistrationBean<>(
                RequestGuardFilter.forOperations());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    /** TRACE llega al filtro, que lo responde; con el valor por omisión, el contenedor lo rechazaría antes. */
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> operationsAllowTrace() {
        return factory -> factory.addConnectorCustomizers(connector -> connector.setAllowTrace(true));
    }
}
