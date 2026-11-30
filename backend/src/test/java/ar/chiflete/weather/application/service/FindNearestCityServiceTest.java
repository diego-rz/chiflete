package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.City;
import ar.chiflete.weather.domain.NearestCity;
import ar.chiflete.weather.domain.UserLocation;

class FindNearestCityServiceTest {

    static final City CORDOBA = new City(3860259, "Córdoba", "Provincia de Córdoba", "Argentina", -31.40648, -64.18853);

    final FakeFinder finder = new FakeFinder();
    final FakeCatalog catalog = new FakeCatalog();
    final FindNearestCityService service = new FindNearestCityService(finder, catalog);
    final LogCapture logs = new LogCapture(FindNearestCityService.class);

    @AfterEach
    void detach() {
        logs.close();
    }

    @Test
    void roundsTheLocationBeforeAskingForTheNearestPlace() {
        finder.answer = OptionalLong.of(3860259);
        catalog.cities.put(3860259L, CORDOBA);

        service.find(-31.41666, -64.18333);

        assertThat(finder.requests).containsExactly(new UserLocation(-31.42, -64.18));
        assertThat(finder.requests.getFirst().latitude()).isEqualTo(-31.42);
        assertThat(finder.requests.getFirst().longitude()).isEqualTo(-64.18);
    }

    @Test
    void returnsTheCityFromTheCatalogWithItsDistance() {
        finder.answer = OptionalLong.of(3860259);
        catalog.cities.put(3860259L, CORDOBA);

        Optional<NearestCity> result = service.find(-31.41666, -64.18333);

        assertThat(result).contains(new NearestCity(CORDOBA, 1.7));
        assertThat(catalog.requests).containsExactly(3860259L);
    }

    @Test
    void logsSuccessWithoutAnythingAboutTheLocation() {
        finder.answer = OptionalLong.of(3860259);
        catalog.cities.put(3860259L, CORDOBA);

        service.find(-31.41666, -64.18333);

        assertThat(logs.events()).hasSize(1);
        Map<String, Object> entry = LogCapture.keyValues(logs.events().getFirst());
        assertThat(entry).containsOnlyKeys("operation", "outcome", "durationMs")
                .containsEntry("operation", "NEAREST_CITY")
                .containsEntry("outcome", "SUCCESS");
        assertThat(LogCapture.fullText(logs.events().getFirst()))
                .doesNotContain("31.4").doesNotContain("64.1").doesNotContain("3860259").doesNotContain("1.7");
    }

    @Test
    void withoutNearbyPlaceThereIsNoCity() {
        assertThat(service.find(-45, -50)).isEmpty();
        assertThat(catalog.requests).isEmpty();
        assertThat(LogCapture.keyValues(logs.events().getFirst())).containsEntry("outcome", "NO_CITY");
    }

    @Test
    void unknownIdInTheCatalogMeansNoCity() {
        finder.answer = OptionalLong.of(42);

        assertThat(service.find(-31.41666, -64.18333)).isEmpty();
        assertThat(LogCapture.keyValues(logs.events().getFirst())).containsEntry("outcome", "NO_CITY");
    }

    @Test
    void providerFailureIsPropagatedAndLoggedWithItsStatus() {
        finder.failure = new ProviderUnavailableException(18);

        assertThatThrownBy(() -> service.find(-31.41666, -64.18333)).isSameAs(finder.failure);
        Map<String, Object> entry = LogCapture.keyValues(logs.events().getFirst());
        assertThat(entry).containsEntry("outcome", "PROVIDER_ERROR").containsEntry("providerStatus", 18);
        assertThat(LogCapture.fullText(logs.events().getFirst())).doesNotContain("31.4").doesNotContain("64.1");
    }

    @Test
    void catalogFailureWithoutStatusIsLoggedWithoutIt() {
        finder.answer = OptionalLong.of(3860259);
        catalog.failure = new ProviderUnavailableException();

        assertThatThrownBy(() -> service.find(-31.41666, -64.18333)).isSameAs(catalog.failure);
        assertThat(LogCapture.keyValues(logs.events().getFirst()))
                .containsEntry("outcome", "PROVIDER_ERROR").doesNotContainKey("providerStatus");
    }

    @Test
    void timeoutIsLoggedAsTimeout() {
        finder.failure = new ProviderTimeoutException();

        assertThatThrownBy(() -> service.find(-31.41666, -64.18333)).isSameAs(finder.failure);
        assertThat(LogCapture.keyValues(logs.events().getFirst())).containsEntry("outcome", "TIMEOUT");
    }

    static final class FakeFinder implements NearbyPlaceFinder {
        final List<UserLocation> requests = new ArrayList<>();
        OptionalLong answer = OptionalLong.empty();
        RuntimeException failure;

        @Override
        public OptionalLong nearest(UserLocation location) {
            requests.add(location);
            if (failure != null) {
                throw failure;
            }
            return answer;
        }
    }

    static final class FakeCatalog implements CityCatalog {
        final List<Long> requests = new ArrayList<>();
        final Map<Long, City> cities = new HashMap<>();
        RuntimeException failure;

        @Override
        public List<City> search(String text, int count) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<City> findById(long id) {
            requests.add(id);
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(cities.get(id));
        }
    }
}
