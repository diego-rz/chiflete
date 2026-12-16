package ar.chiflete.weather.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.CityCatalog;
import ar.chiflete.weather.application.port.out.NearbyPlaceFinder;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.service.Gates.RecordingMetrics;
import ar.chiflete.weather.domain.City;
import ar.chiflete.weather.domain.NearestCity;
import ar.chiflete.weather.domain.UserLocation;
import ar.chiflete.weather.support.MutableClock;

class FindNearestCityServiceTest {

    static final City CORDOBA = new City(3860259, "Córdoba", "Provincia de Córdoba", "Argentina", -31.40648, -64.18853);

    /** GeoNames admite 2 identificaciones por hora (6 créditos) y Open-Meteo, 3 llamadas por minuto. */
    final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T12:00:00Z"));
    final RecordingMetrics metrics = new RecordingMetrics();
    final FakeFinder finder = new FakeFinder();
    final FakeCatalog catalog = new FakeCatalog();
    final FindNearestCityService service =
            new FindNearestCityService(finder, catalog, Gates.limited(clock, 3, 6), metrics);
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
        // El código 10 (credencial inválida) sigue siendo un fallo del proveedor; el 18, 19 y 20 son cupo agotado.
        finder.failure = new ProviderUnavailableException(10);

        assertThatThrownBy(() -> service.find(-31.41666, -64.18333)).isSameAs(finder.failure);
        Map<String, Object> entry = LogCapture.keyValues(logs.events().getFirst());
        assertThat(entry).containsEntry("outcome", "PROVIDER_ERROR").containsEntry("providerStatus", 10);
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

    // ---- Credencial, topes y pausa (005, FR-001, FR-002, FR-005, FR-007, FR-009, FR-054, FR-055) ----

    private void locate() {
        service.find(-31.41666, -64.18333);
    }

    private void giveAnswer() {
        finder.answer = OptionalLong.of(3860259);
        catalog.cities.put(3860259L, CORDOBA);
    }

    @Test
    void withoutCredentialItRespondsAsAProviderFailureWithoutReservingConsumption() {
        finder.configured = false;
        giveAnswer();

        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(this::locate).isExactlyInstanceOf(ProviderUnavailableException.class);
        }

        assertThat(finder.requests).isEmpty();
        assertThat(catalog.requests).isEmpty();
        assertThat(metrics.busy).isEmpty();
        assertThat(LogCapture.keyValues(logs.events().getFirst())).containsEntry("outcome", "PROVIDER_ERROR");
        // Nada quedó reservado: con credencial, caben las dos identificaciones del tope.
        finder.configured = true;
        locate();
        locate();
    }

    @Test
    void theCredentialIsCheckedBeforeTheLimits() {
        giveAnswer();
        locate();
        locate();
        finder.configured = false;

        // GeoNames está al tope, pero sin credencial prevalece el 502.
        assertThatThrownBy(this::locate).isExactlyInstanceOf(ProviderUnavailableException.class);
        assertThat(metrics.busy).isEmpty();
    }

    @Test
    void anInvalidLocationIsRejectedBeforeAnythingElse() {
        giveAnswer();
        locate();
        locate();
        logs.events().clear();

        assertThatThrownBy(() -> service.find(91, 0)).isInstanceOf(IllegalArgumentException.class);

        assertThat(logs.events()).isEmpty();
        assertThat(metrics.busy).isEmpty();
    }

    @Test
    void reservesGeoNamesAndOpenMeteoTogether() {
        giveAnswer();
        locate();
        locate();

        // Cada identificación gastó 3 de los 6 créditos y 1 de las 3 llamadas de Open-Meteo.
        assertThatThrownBy(this::locate).isInstanceOfSatisfying(ProviderBusyException.class, busy -> {
            assertThat(busy.provider()).isEqualTo(Provider.GEONAMES);
            assertThat(busy.reason()).isEqualTo(BusyReason.LIMIT_REACHED);
        });
        assertThat(finder.requests).hasSize(2);
        assertThat(catalog.requests).hasSize(2);
    }

    @Test
    void withGeoNamesAtItsLimitNeitherProviderIsCalledAndOpenMeteoIsNotReserved() {
        ProviderGate gate = Gates.limited(clock, 3, 6);
        FindNearestCityService shared = new FindNearestCityService(finder, catalog, gate, metrics);
        giveAnswer();
        shared.find(-31.41666, -64.18333);
        shared.find(-31.41666, -64.18333);
        logs.events().clear();

        assertThatThrownBy(() -> shared.find(-31.41666, -64.18333)).isInstanceOf(ProviderBusyException.class);

        assertThat(finder.requests).hasSize(2);
        assertThat(catalog.requests).hasSize(2);
        assertThat(LogCapture.keyValues(logs.events().getFirst()))
                .containsEntry("operation", "NEAREST_CITY")
                .containsEntry("outcome", "SERVICE_BUSY")
                .containsEntry("provider", "GEONAMES")
                .containsEntry("reason", "LIMIT_REACHED")
                .containsOnlyKeys("operation", "outcome", "durationMs", "provider", "reason");
        assertThat(LogCapture.fullText(logs.events().getFirst())).doesNotContain("31.4").doesNotContain("64.1");
        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.GEONAMES, BusyReason.LIMIT_REACHED));
        // Todo o nada: de las 3 llamadas de Open-Meteo del minuto quedó una, que el rechazo no reservó.
        assertThat(gate.call(Provider.OPEN_METEO, () -> "libre")).isEqualTo("libre");
        assertThatThrownBy(() -> gate.call(Provider.OPEN_METEO, () -> "ya no")).isInstanceOf(ProviderBusyException.class);
    }

    @Test
    void withOpenMeteoAtItsLimitNeitherProviderIsCalledAndGeoNamesIsNotReserved() {
        ProviderGate gate = Gates.limited(clock, 1, 6);
        FindNearestCityService shared = new FindNearestCityService(finder, catalog, gate, metrics);
        giveAnswer();
        shared.find(-31.41666, -64.18333);

        assertThatThrownBy(() -> shared.find(-31.41666, -64.18333)).isInstanceOfSatisfying(ProviderBusyException.class,
                busy -> assertThat(busy.provider()).isEqualTo(Provider.OPEN_METEO));

        assertThat(finder.requests).hasSize(1);
        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.OPEN_METEO, BusyReason.LIMIT_REACHED));
        // De los 6 créditos de GeoNames quedan 3, que el rechazo no reservó.
        assertThat(gate.call(Provider.GEONAMES, () -> "libre")).isEqualTo("libre");
    }

    @Test
    void withBothProvidersAtTheirLimitItCountsOneRejectionByGeoNames() {
        FindNearestCityService tight = new FindNearestCityService(finder, catalog, Gates.limited(clock, 1, 3), metrics);
        giveAnswer();
        tight.find(-31.41666, -64.18333);

        assertThatThrownBy(() -> tight.find(-31.41666, -64.18333)).isInstanceOf(ProviderBusyException.class);

        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.GEONAMES, BusyReason.LIMIT_REACHED));
    }

    @Test
    void aGeoNamesQuotaNoticeAnswersBusyWithoutCallingOpenMeteoAndPausesIt() {
        finder.failure = new ProviderQuotaExhaustedException(false);

        assertThatThrownBy(this::locate).isInstanceOfSatisfying(ProviderBusyException.class, busy -> {
            assertThat(busy.provider()).isEqualTo(Provider.GEONAMES);
            assertThat(busy.reason()).isEqualTo(BusyReason.QUOTA_EXHAUSTED);
        });
        finder.failure = null;
        giveAnswer();
        assertThatThrownBy(this::locate).isInstanceOf(ProviderBusyException.class);

        assertThat(finder.requests).as("la pausa no llama a GeoNames").hasSize(1);
        assertThat(catalog.requests).isEmpty();
        assertThat(logs.events()).hasSize(2).allSatisfy(event -> assertThat(LogCapture.keyValues(event))
                .containsEntry("outcome", "SERVICE_BUSY").containsEntry("provider", "GEONAMES")
                .containsEntry("reason", "QUOTA_EXHAUSTED"));
        assertThat(metrics.busy).hasSize(2);
    }

    @Test
    void anOpenMeteoQuotaNoticeWhileCompletingTheCityAnswersBusy() {
        giveAnswer();
        catalog.failure = new ProviderQuotaExhaustedException(true);

        assertThatThrownBy(this::locate).isInstanceOfSatisfying(ProviderBusyException.class, busy -> {
            assertThat(busy.provider()).isEqualTo(Provider.OPEN_METEO);
            assertThat(busy.reason()).isEqualTo(BusyReason.QUOTA_EXHAUSTED);
        });
        assertThat(metrics.busy).containsExactly(new RecordingMetrics.Busy(Provider.OPEN_METEO, BusyReason.QUOTA_EXHAUSTED));
    }

    @Test
    void aLocationWithoutPlaceStillConsumesBothLimits() {
        // Sin localidad cercana no se llama a Open-Meteo, pero su llamada reservada no se devuelve.
        FindNearestCityService tight = new FindNearestCityService(finder, catalog, Gates.limited(clock, 2, 100), metrics);

        assertThat(tight.find(-45, -50)).isEmpty();
        assertThat(tight.find(-45, -50)).isEmpty();

        assertThatThrownBy(() -> tight.find(-45, -50)).isInstanceOfSatisfying(ProviderBusyException.class,
                busy -> assertThat(busy.provider()).isEqualTo(Provider.OPEN_METEO));
        assertThat(catalog.requests).isEmpty();
    }

    static final class FakeFinder implements NearbyPlaceFinder {
        final List<UserLocation> requests = new ArrayList<>();
        OptionalLong answer = OptionalLong.empty();
        RuntimeException failure;
        boolean configured = true;

        @Override
        public boolean isConfigured() {
            return configured;
        }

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
