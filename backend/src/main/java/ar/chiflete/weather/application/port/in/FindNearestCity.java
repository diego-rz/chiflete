package ar.chiflete.weather.application.port.in;

import java.util.Optional;

import ar.chiflete.weather.domain.NearestCity;

/**
 * Ciudad más cercana a la ubicación del usuario (002, FR-007). Vacío si no hay ninguna a 300 km o
 * menos (FR-011b). Coordenadas fuera de rango → {@link IllegalArgumentException}.
 */
public interface FindNearestCity {

    Optional<NearestCity> find(double latitude, double longitude);
}
