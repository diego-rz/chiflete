package ar.chiflete.weather.application.port.out;

import java.util.List;
import java.util.Optional;

import ar.chiflete.weather.domain.City;

/** Proveedor de ciudades. */
public interface CityCatalog {

    /** Hasta {@code count} ciudades cuyo nombre empieza por {@code text}, en el orden del proveedor. */
    List<City> search(String text, int count);

    /** La ciudad con ese id (de GeoNames), con los mismos datos que en la búsqueda; vacío si no existe. */
    Optional<City> findById(long id);
}
