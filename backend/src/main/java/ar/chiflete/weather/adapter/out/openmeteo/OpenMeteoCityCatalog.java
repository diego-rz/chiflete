package ar.chiflete.weather.adapter.out.openmeteo;

import java.util.List;
import java.util.Optional;

import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import ar.chiflete.weather.adapter.out.ProviderCalls;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.City;

/**
 * Búsqueda de ciudades con la Geocoding API de Open-Meteo (research R1). El texto va como variable
 * de la plantilla de URI: se codifica y no aparece en la etiqueta {@code uri} de las métricas.
 */
public class OpenMeteoCityCatalog implements CityCatalog {

    static final String SEARCH_URI = "/v1/search?name={name}&count={count}&language=es&format=json";
    static final String GET_URI = "/v1/get?id={id}&language=es&format=json";

    private final RestClient client;
    private final RestClient lookupClient;

    /**
     * @param client       búsqueda por nombre (tiempos de 001: 1 s + 3 s)
     * @param lookupClient consulta por id de la funcionalidad 002, con tiempos más cortos porque
     *                     va después de GeoNames en la misma petición (research R5)
     */
    public OpenMeteoCityCatalog(RestClient client, RestClient lookupClient) {
        this.client = client;
        this.lookupClient = lookupClient;
    }

    @Override
    public List<City> search(String text, int count) {
        SearchResponse response = ProviderCalls.call(() -> client.get()
                .uri(SEARCH_URI, text, count)
                .retrieve()
                .body(SearchResponse.class), OpenMeteoQuota::translate);
        if (response == null || response.results() == null) {
            return List.of();
        }
        return response.results().stream()
                .map(OpenMeteoCityCatalog::toCity)
                .toList();
    }

    /** Motivo con el que Open-Meteo responde {@code 400} a un id inexistente (research R1). */
    static final String NOT_FOUND_REASON = "Location ID not found.";

    /**
     * Ciudad por id de GeoNames (002). Un id inexistente llega como {@code 400} con un motivo
     * concreto y significa "ninguna ciudad"; un {@code 429} informa cupo agotado (005); cualquier otro
     * error es un fallo del proveedor.
     */
    @Override
    public Optional<City> findById(long id) {
        return ProviderCalls.call(() -> lookupClient.get()
                .uri(GET_URI, id)
                .exchange((request, response) -> {
                    if (!response.getStatusCode().isError()) {
                        return Optional.ofNullable(response.bodyTo(Result.class)).map(OpenMeteoCityCatalog::toCity);
                    }
                    if (response.getStatusCode().value() == OpenMeteoQuota.TOO_MANY_REQUESTS) {
                        ErrorResponse error = readQuietly(response);
                        throw OpenMeteoQuota.notice(response.getHeaders(), error == null ? null : error.reason());
                    }
                    if (response.getStatusCode().value() == 400) {
                        ErrorResponse error = response.bodyTo(ErrorResponse.class);
                        if (error != null && NOT_FOUND_REASON.equals(error.reason())) {
                            return Optional.<City>empty();
                        }
                    }
                    throw new ProviderUnavailableException();
                }), OpenMeteoQuota::translate);
    }

    /** El cuerpo de error, o {@code null} si no se puede leer: el motivo solo sirve para clasificar. */
    private static ErrorResponse readQuietly(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.bodyTo(ErrorResponse.class);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static City toCity(Result r) {
        return new City(r.id(), r.name(), r.admin1(), r.country(), r.latitude(), r.longitude());
    }

    /** El texto no se guarda ni se registra: solo se compara con su comienzo (005, research R2). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErrorResponse(String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SearchResponse(List<Result> results) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Result(long id, String name, double latitude, double longitude, String admin1, String country) {
    }
}
