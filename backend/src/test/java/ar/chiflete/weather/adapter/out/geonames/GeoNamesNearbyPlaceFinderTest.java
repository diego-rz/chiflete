package ar.chiflete.weather.adapter.out.geonames;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.UserLocation;

/** Localidad más cercana con findNearbyPlaceNameJSON de GeoNames (research R2). */
class GeoNamesNearbyPlaceFinderTest {

    static final String BASE = "https://geonames.test";
    static final String USERNAME = "test-user";

    MockRestServiceServer server;
    GeoNamesNearbyPlaceFinder finder;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        finder = new GeoNamesNearbyPlaceFinder(builder.build(), USERNAME);
    }

    static String nearbyUrl(String lat, String lng) {
        return BASE + "/findNearbyPlaceNameJSON?lat=" + lat + "&lng=" + lng
                + "&maxRows=1&cities=cities1000&radius=300&username=" + USERNAME;
    }

    @Test
    void asksForTheNearestCityOfAtLeast1000InhabitantsWithin300Km() {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(Fixtures.read("nearby-cordoba.json"), MediaType.APPLICATION_JSON));

        assertThat(finder.nearest(new UserLocation(-31.42, -64.18))).hasValue(3860259);
        server.verify();
    }

    @Test
    void noPlaceWithinTheRadiusMeansEmpty() {
        server.expect(requestTo(nearbyUrl("-45.0", "-50.0")))
                .andRespond(withSuccess(Fixtures.read("nearby-empty.json"), MediaType.APPLICATION_JSON));

        assertThat(finder.nearest(new UserLocation(-45, -50))).isEmpty();
    }

    @Test
    void noResultStatusMeansEmpty() {
        server.expect(requestTo(nearbyUrl("-45.0", "-50.0")))
                .andRespond(withSuccess("{\"status\":{\"message\":\"no result found\",\"value\":15}}",
                        MediaType.APPLICATION_JSON));

        assertThat(finder.nearest(new UserLocation(-45, -50))).isEmpty();
    }

    @ParameterizedTest(name = "{0} con HTTP {1} → providerStatus {2}")
    @CsvSource({
            "error-radius.json, 200, 24",
            "error-invalid-user.json, 401, 10"})
    void statusErrorsAreProviderFailuresWhateverTheHttpStatus(String fixture, int http, int code) {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andRespond(withStatus(HttpStatusCode.valueOf(http))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Fixtures.read(fixture)));

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isInstanceOfSatisfying(ProviderUnavailableException.class,
                        e -> assertThat(e.providerStatus()).hasValue(code));
    }

    @ParameterizedTest(name = "{0}: código {2}")
    @CsvSource({
            "error-daily-limit.json, 200, 18",
            "error-hourly-limit.json, 200, 19",
            "error-weekly-limit.json, 200, 20"})
    void exhaustedQuotaCodesAreReportedAsSuchWhateverTheHttpStatus(String fixture, int http, int code) {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andRespond(withStatus(HttpStatusCode.valueOf(http))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Fixtures.read(fixture)));

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isExactlyInstanceOf(ProviderQuotaExhaustedException.class)
                .satisfies(thrown -> {
                    ProviderQuotaExhaustedException e = (ProviderQuotaExhaustedException) thrown;
                    // GeoNames no informa un cupo por minuto: siempre la pausa de 15 minutos (FR-005).
                    assertThat(e.perMinute()).isFalse();
                    // El texto del proveedor ("demo", los créditos) no sale de la excepción (FR-053).
                    assertThat(e.getMessage()).isNull();
                    assertThat(e.getCause()).isNull();
                    assertThat(e.toString()).doesNotContain("demo").doesNotContain("credits");
                });
    }

    @Test
    void exhaustedQuotaCodeWithAnHttpErrorIsStillReportedAsSuch() {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andRespond(withStatus(HttpStatusCode.valueOf(401))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Fixtures.read("error-hourly-limit.json")));

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isInstanceOf(ProviderQuotaExhaustedException.class);
    }

    @Test
    void anHttp429WithoutAStatusObjectIsAProviderFailure() {
        // Solo los códigos 18, 19 y 20 del objeto status informan cupo agotado.
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":true,\"reason\":\"Too many concurrent requests.\"}"));

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isExactlyInstanceOf(ProviderUnavailableException.class);
    }

    @Test
    void isConfiguredOnlyWithAUsername() {
        RestClient client = RestClient.builder().baseUrl(BASE).build();

        assertThat(finder.isConfigured()).isTrue();
        assertThat(new GeoNamesNearbyPlaceFinder(client, "").isConfigured()).isFalse();
        assertThat(new GeoNamesNearbyPlaceFinder(client, "  ").isConfigured()).isFalse();
        assertThat(new GeoNamesNearbyPlaceFinder(client, null).isConfigured()).isFalse();
    }

    @Test
    void serverErrorWithoutStatusIsAProviderFailure() {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18"))).andRespond(withServerError());

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isInstanceOfSatisfying(ProviderUnavailableException.class,
                        e -> assertThat(e.providerStatus()).isEmpty());
    }

    @Test
    void readTimeoutIsAProviderTimeout() {
        server.expect(requestTo(nearbyUrl("-31.42", "-64.18")))
                .andRespond(request -> {
                    throw new SocketTimeoutException("Read timed out");
                });

        assertThatThrownBy(() -> finder.nearest(new UserLocation(-31.42, -64.18)))
                .isInstanceOf(ProviderTimeoutException.class);
    }

    @Test
    void withoutUsernameFailsWithoutCallingGeoNames() {
        GeoNamesNearbyPlaceFinder unconfigured = new GeoNamesNearbyPlaceFinder(RestClient.builder().baseUrl(BASE).build(), " ");

        assertThatThrownBy(() -> unconfigured.nearest(new UserLocation(-31.42, -64.18)))
                .isInstanceOf(ProviderUnavailableException.class);
    }
}
