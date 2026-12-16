package ar.chiflete.weather.adapter.out.geonames;

import java.util.List;
import java.util.OptionalLong;
import java.util.Set;

import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import ar.chiflete.weather.adapter.out.ProviderCalls;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.UserLocation;

/**
 * Localidad más cercana con {@code findNearbyPlaceNameJSON} de GeoNames (research R2, ADR 0002).
 * Solo localidades de 1 000 habitantes o más ({@code cities1000}) a 300 km como máximo, el radio
 * máximo del servicio gratuito.
 *
 * <p>La ubicación y el usuario van como variables de la plantilla de URI: no aparecen en la
 * etiqueta {@code uri} de las métricas. La ubicación ya llega redondeada a ~1 km.
 *
 * <p>GeoNames informa sus errores con un objeto {@code status} y no siempre con un estado HTTP de
 * error (cupo agotado: 200; usuario inválido: 401), así que el objeto se comprueba en toda
 * respuesta. Sin localidad en el radio responde una lista vacía (o, por si acaso, el código 15). Los
 * códigos 18, 19 y 20 informan cupo agotado (005); cualquier otro es un fallo del proveedor.
 */
public class GeoNamesNearbyPlaceFinder implements NearbyPlaceFinder {

    static final String NEARBY_URI =
            "/findNearbyPlaceNameJSON?lat={lat}&lng={lng}&maxRows=1&cities=cities1000&radius=300&username={username}";

    /** "no result found" en la documentación de excepciones de GeoNames. */
    static final int NO_RESULT = 15;

    /** Códigos de cupo agotado: diario, por hora y semanal (research R2). Siempre pausa de 15 minutos. */
    static final Set<Integer> QUOTA_EXHAUSTED = Set.of(18, 19, 20);

    private final RestClient client;
    private final String username;

    public GeoNamesNearbyPlaceFinder(RestClient client, String username) {
        this.client = client;
        this.username = username;
    }

    @Override
    public boolean isConfigured() {
        return username != null && !username.isBlank();
    }

    @Override
    public OptionalLong nearest(UserLocation location) {
        if (!isConfigured()) {
            // Credencial no configurada (research R4): se responde como un fallo del proveedor.
            throw new ProviderUnavailableException();
        }
        return ProviderCalls.call(() -> client.get()
                .uri(NEARBY_URI, location.latitude(), location.longitude(), username)
                .exchange((request, response) -> interpret(
                        response.getStatusCode().isError(), response.bodyTo(NearbyResponse.class))));
    }

    private static OptionalLong interpret(boolean httpError, NearbyResponse body) {
        if (body != null && body.status() != null) {
            if (body.status().value() == NO_RESULT) {
                return OptionalLong.empty();
            }
            if (QUOTA_EXHAUSTED.contains(body.status().value())) {
                throw new ProviderQuotaExhaustedException(false);
            }
            throw new ProviderUnavailableException(body.status().value());
        }
        if (httpError || body == null) {
            throw new ProviderUnavailableException();
        }
        if (body.geonames() == null || body.geonames().isEmpty()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(body.geonames().getFirst().geonameId());
    }

    /** Solo se lee el id: los nombres vienen de Open-Meteo y la distancia la calcula el dominio. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record NearbyResponse(List<Place> geonames, Status status) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Place(long geonameId) {
    }

    /** El mensaje no se lee: podría repetir parámetros de la petición. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Status(int value) {
    }
}
