package ar.chiflete.weather.application.service;

import java.util.Optional;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.port.out.UsageMetrics;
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
 *
 * <p>Orden (005, R1, R3): validar la ubicación → credencial → topes → proveedor. Sin credencial
 * responde como un fallo del proveedor sin reservar consumo. Con ella reserva de una vez GeoNames y
 * Open-Meteo: si alguno está saturado no llama a ninguno. Lo que no llega a llamar (sin localidad
 * cercana, fallo de GeoNames) cuenta igual: no se devuelve consumo.
 */
public class FindNearestCityService implements FindNearestCity {

    private static final Logger log = LoggerFactory.getLogger(FindNearestCityService.class);

    private final NearbyPlaceFinder finder;
    private final CityCatalog catalog;
    private final ProviderGate gate;
    private final UsageMetrics metrics;

    public FindNearestCityService(NearbyPlaceFinder finder, CityCatalog catalog, ProviderGate gate,
            UsageMetrics metrics) {
        this.finder = finder;
        this.catalog = catalog;
        this.gate = gate;
        this.metrics = metrics;
    }

    @Override
    public Optional<NearestCity> find(double latitude, double longitude) {
        UserLocation location = new UserLocation(latitude, longitude);
        OperationLog operation = OperationLog.start(log, "NEAREST_CITY", metrics);
        Optional<City> city = operation.run(() -> {
            if (!finder.isConfigured()) {
                throw new ProviderUnavailableException();
            }
            // GeoNames primero: si los dos están al tope, el rechazo se atribuye a GeoNames (FR-055).
            try (ProviderGate.Reservation reservation = gate.acquire(Provider.GEONAMES, Provider.OPEN_METEO)) {
                OptionalLong id = reservation.call(Provider.GEONAMES, () -> finder.nearest(location));
                return id.isPresent()
                        ? reservation.call(Provider.OPEN_METEO, () -> catalog.findById(id.getAsLong()))
                        : Optional.<City>empty();
            }
        });
        operation.finish(city.isPresent() ? "SUCCESS" : "NO_CITY");
        return city.map(c -> new NearestCity(c,
                Distance.kilometers(location.latitude(), location.longitude(), c.latitude(), c.longitude())));
    }
}
