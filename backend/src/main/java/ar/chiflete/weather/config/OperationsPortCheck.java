package ar.chiflete.weather.config;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * El acceso de operación y el de la API no pueden compartir puerto (005, FR-040, research R11): con el
 * mismo, Spring Boot sirve todo en un solo contexto y los filtros de los dos accesos se apilan, de modo que
 * toda ruta respondería 404. Se impide el arranque, como con un tope de uso no válido. Sin
 * {@code server.port} la API usa el 8080. Un puerto 0 (aleatorio, el de las pruebas) no se compara. El
 * mensaje no repite el valor.
 */
@Component
class OperationsPortCheck {

    private static final int DEFAULT_API_PORT = 8080;

    OperationsPortCheck(Environment environment) {
        // Sin server.port, Spring Boot sirve la API en el 8080.
        int api = environment.getProperty("server.port", Integer.class, DEFAULT_API_PORT);
        Integer operations = environment.getProperty("management.server.port", Integer.class);
        if (api > 0 && operations != null && api == operations) {
            throw new IllegalStateException(
                    "MANAGEMENT_PORT (management.server.port) no puede ser el puerto de la API (server.port)");
        }
    }
}
