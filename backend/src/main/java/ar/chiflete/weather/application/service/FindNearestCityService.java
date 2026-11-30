package ar.chiflete.weather.application.service;

import java.util.Optional;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.domain.City;
import ar.chiflete.weather.domain.Distance;
import ar.chiflete.weather.domain.NearestCity;
import ar.chiflete.weather.domain.UserLocation;

/**
 * Caso de uso de la ciudad más cercana (002): reduce la ubicación a ~1 km, pide la localidad a
 * {@link NearbyPlaceFinder}, la completa con {@link CityCatalog#findById} y calcula la distancia
 * contra las coordenadas de esa ciudad.
 *
 * <p>Registra cada petición con su resultado y duración, y nada más: ni la ubicación, ni la ciudad,
 * ni la distancia, que juntas la revelarían (FR-020, FR-021).
 */
public class FindNearestCityService implements FindNearestCity {

    private static final Logger log = LoggerFactory.getLogger(FindNearestCityService.class);

    private final NearbyPlaceFinder finder;
    private final CityCatalog catalog;

    public FindNearestCityService(NearbyPlaceFinder finder, CityCatalog catalog) {
        this.finder = finder;
        this.catalog = catalog;
    }

    @Override
    public Optional<NearestCity> find(double latitude, double longitude) {
        UserLocation location = new UserLocation(latitude, longitude);
        OperationLog operation = OperationLog.start(log, "NEAREST_CITY");
        Optional<City> city = operation.run(() -> {
            OptionalLong id = finder.nearest(location);
            return id.isPresent() ? catalog.findById(id.getAsLong()) : Optional.<City>empty();
        });
        operation.finish(city.isPresent() ? "SUCCESS" : "NO_CITY");
        return city.map(c -> new NearestCity(c,
                Distance.kilometers(location.latitude(), location.longitude(), c.latitude(), c.longitude())));
    }
}
