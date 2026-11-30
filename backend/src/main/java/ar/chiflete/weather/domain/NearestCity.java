package ar.chiflete.weather.domain;

import java.util.Objects;

/**
 * Ciudad más cercana a la ubicación del usuario y su distancia en km, con 1 decimal
 * (data-model.md, FR-007, FR-011a).
 */
public record NearestCity(City city, double distance) {

    public NearestCity {
        Objects.requireNonNull(city, "city");
        if (!(distance >= 0)) {
            throw new IllegalArgumentException("distance must be non-negative");
        }
    }
}
