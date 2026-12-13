package ar.chiflete.weather.application.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.UsageMetrics;
import ar.chiflete.weather.domain.City;
import ar.chiflete.weather.domain.CitySearchQuery;
import ar.chiflete.weather.domain.SearchPage;

/**
 * Caso de uso de búsqueda. Registra cada petición con su {@code offset}, resultado y duración,
 * nunca con el texto buscado (FR-028a, FR-028b). Orden: validar → topes → proveedor (005, R3).
 */
public class SearchCitiesService implements SearchCities {

    private static final Logger log = LoggerFactory.getLogger(SearchCitiesService.class);

    private final CityCatalog catalog;
    private final ProviderGate gate;
    private final UsageMetrics metrics;

    public SearchCitiesService(CityCatalog catalog, ProviderGate gate, UsageMetrics metrics) {
        this.catalog = catalog;
        this.gate = gate;
        this.metrics = metrics;
    }

    @Override
    public SearchPage search(String text, int offset, int limit) {
        CitySearchQuery query = CitySearchQuery.of(text, offset, limit);
        OperationLog operation = OperationLog.start(log, "SEARCH", metrics).with("offset", query.offset());
        List<City> results = operation.run(
                () -> gate.call(Provider.OPEN_METEO, () -> catalog.search(query.text(), query.providerCount())));
        SearchPage page = SearchPage.from(results, query.offset(), query.limit());
        operation.finish(page.items().isEmpty() ? "NO_RESULTS" : "SUCCESS");
        return page;
    }
}
