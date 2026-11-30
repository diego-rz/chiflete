package ar.chiflete.weather.application.port.out;

import java.util.OptionalLong;

import ar.chiflete.weather.domain.UserLocation;

/**
 * Proveedor de geocodificación inversa: id de GeoNames de la localidad más cercana (de 1 000
 * habitantes o más, a 300 km como máximo), o vacío si no hay ninguna (research R2).
 */
public interface NearbyPlaceFinder {

    OptionalLong nearest(UserLocation location);
}
