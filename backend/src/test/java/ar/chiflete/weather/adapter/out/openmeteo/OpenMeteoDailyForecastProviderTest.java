package ar.chiflete.weather.adapter.out.openmeteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.domain.DailyObservation;
import ar.chiflete.weather.domain.ObservedForecast;

class OpenMeteoDailyForecastProviderTest {

    private static final String BASE = "https://forecast.test";
    private static final String EXPECTED_URL = BASE + "/v1/forecast?latitude=-31.4135&longitude=-64.18105"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
            + "wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset"
            + "&timezone=auto&forecast_days=7";

    private MockRestServiceServer server;
    private OpenMeteoDailyForecastProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new OpenMeteoDailyForecastProvider(builder.build());
    }

    private ObservedForecast respondForecast(String body) {
        server.expect(requestTo(EXPECTED_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        ObservedForecast forecast = provider.daily(-31.4135, -64.18105);
        server.verify();
        return forecast;
    }

    private List<DailyObservation> respond(String body) {
        return respondForecast(body).days();
    }

    @Test
    void requestsSevenLocalDaysAndMapsEveryValue() {
        List<DailyObservation> days = respond(Fixtures.read("daily-cordoba.json"));

        assertThat(days).hasSize(7);
        assertThat(days).extracting(DailyObservation::date).containsExactly(
                LocalDate.parse("2026-12-04"), LocalDate.parse("2026-12-05"), LocalDate.parse("2026-12-06"),
                LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-08"), LocalDate.parse("2026-12-09"),
                LocalDate.parse("2026-12-10"));
        assertThat(days.getFirst()).isEqualTo(new DailyObservation(LocalDate.parse("2026-12-04"), 3, 24.3, 14.8, 0,
                16.6, 30, 8.90, LocalDateTime.parse("2026-12-04T06:04"), LocalDateTime.parse("2026-12-04T20:09")));
        assertThat(days.getLast()).isEqualTo(new DailyObservation(LocalDate.parse("2026-12-10"), 3, 28.2, 17.3, 38,
                10.6, 177, 4.40, LocalDateTime.parse("2026-12-10T06:05"), LocalDateTime.parse("2026-12-10T20:14")));
    }

    @Test
    void theFirstDayIsTheLocalDateOfTheCity() {
        List<DailyObservation> days = respond(Fixtures.read("daily-tokyo.json"));

        assertThat(days.getFirst().date()).isEqualTo(LocalDate.parse("2026-12-05"));
        assertThat(days.getFirst().sunrise()).isEqualTo(LocalDateTime.parse("2026-12-05T06:35"));
    }

    @Test
    void passesThePolarNightMidnightsThroughUnchanged() {
        DailyObservation first = respond(Fixtures.read("daily-longyearbyen-polar-night.json")).getFirst();

        assertThat(first.sunrise()).isEqualTo(LocalDateTime.parse("2026-12-04T00:00"));
        assertThat(first.sunset()).isEqualTo(LocalDateTime.parse("2026-12-04T00:00"));
        assertThat(first.uvIndexMax()).isEqualTo(0.0);
    }

    @Test
    void passesTheMidnightSunNextDayMidnightThroughUnchanged() {
        DailyObservation first = respond(Fixtures.read("daily-mcmurdo-midnight-sun.json")).getFirst();

        assertThat(first.date()).isEqualTo(LocalDate.parse("2026-12-05"));
        assertThat(first.sunrise()).isEqualTo(LocalDateTime.parse("2026-12-05T00:00"));
        assertThat(first.sunset()).isEqualTo(LocalDateTime.parse("2026-12-06T00:00"));
    }

    @Test
    void nullsAndMissingArraysAreMissingValues() {
        List<DailyObservation> days = respond(Fixtures.read("daily-partial.json"));

        assertThat(days).hasSize(7);
        assertThat(days.get(1).temperatureMinCelsius()).isNull();
        assertThat(days.get(2).precipitationProbabilityPercent()).isNull();
        assertThat(days.get(3).windDirectionDegrees()).isNull();
        assertThat(days.get(4).weatherCode()).isNull();
        assertThat(days.get(5).sunrise()).isNull();
        assertThat(days).extracting(DailyObservation::uvIndexMax).containsOnlyNulls();
        // Un cero informado no es un dato ausente (FR-015).
        assertThat(days.getFirst().precipitationProbabilityPercent()).isZero();
        assertThat(days.getFirst().windSpeedMaxKmh()).isZero();
        assertThat(days.get(1).temperatureMaxCelsius()).isEqualTo(26.6);
    }

    @Test
    void shortArraysLeaveTheMissingDaysEmpty() {
        String body = """
                {"daily":{"time":["2026-12-04","2026-12-05"],"weather_code":[3],
                "temperature_2m_max":[24.3,26.6,31.0]}}""";

        List<DailyObservation> days = respond(body);

        assertThat(days).hasSize(2);
        assertThat(days.get(0).weatherCode()).isEqualTo(3);
        assertThat(days.get(1).weatherCode()).isNull();
        assertThat(days.get(1).temperatureMaxCelsius()).isEqualTo(26.6);
    }

    @Test
    void keepsAtMostSevenDays() {
        String body = """
                {"daily":{"time":["2026-12-04","2026-12-05","2026-12-06","2026-12-07","2026-12-08",
                "2026-12-09","2026-12-10","2026-12-11"]}}""";

        assertThat(respond(body)).hasSize(7);
    }

    @Test
    void emptyArraysMeanNoDays() {
        assertThat(respond(Fixtures.read("daily-empty.json"))).isEmpty();
    }

    @Test
    void missingDailyBlockMeansNoDays() {
        assertThat(respond("{}")).isEmpty();
    }

    @Test
    void aDayWithoutALegibleDateMakesTheResponseInvalid() {
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withSuccess("{\"daily\":{\"time\":[\"04/12/2026\"]}}", MediaType.APPLICATION_JSON));

        Throwable thrown = catchThrowable(() -> provider.daily(-31.4135, -64.18105));

        assertThat(thrown).isExactlyInstanceOf(ProviderUnavailableException.class);
        assertThat(thrown.getMessage()).isNull();
    }

    @Test
    void anIllegibleSunriseOrSunsetIsAMissingValue() {
        String body = """
                {"daily":{"time":["2026-12-04","2026-12-05"],"weather_code":[3,3],
                "sunrise":["06:04","2026-12-05T06:04"],"sunset":["2026-12-04T20:09","20:10"]}}""";

        List<DailyObservation> days = respond(body);

        assertThat(days).hasSize(2);
        assertThat(days.get(0).sunrise()).isNull();
        assertThat(days.get(0).sunset()).isEqualTo(LocalDateTime.parse("2026-12-04T20:09"));
        assertThat(days.get(0).weatherCode()).isEqualTo(3);
        assertThat(days.get(1).sunrise()).isEqualTo(LocalDateTime.parse("2026-12-05T06:04"));
        assertThat(days.get(1).sunset()).isNull();
    }

    // ---- La zona de la ciudad (005, US8, FR-066) ----

    @Test
    void deliversTheTimeZoneOfTheCityNextToTheDays() {
        ObservedForecast cordoba = respondForecast(Fixtures.read("daily-cordoba.json"));
        assertThat(cordoba.zone()).contains(ZoneId.of("America/Argentina/Cordoba"));
        assertThat(cordoba.days()).hasSize(7);

        server.reset();
        assertThat(respondForecast(Fixtures.read("daily-tokyo.json")).zone()).contains(ZoneId.of("Asia/Tokyo"));
    }

    @Test
    void aMissingTimeZoneIsAnEmptyZoneAndTheDaysAreStillDelivered() {
        String body = """
                {"daily":{"time":["2026-12-04","2026-12-05"],"weather_code":[3,3]}}""";

        ObservedForecast forecast = respondForecast(body);

        assertThat(forecast.zone()).isEmpty();
        assertThat(forecast.days()).hasSize(2);
    }

    @Test
    void aNullOrBlankTimeZoneIsAnEmptyZone() {
        String withNull = """
                {"timezone":null,"daily":{"time":["2026-12-04"]}}""";
        assertThat(respondForecast(withNull).zone()).isEmpty();

        server.reset();
        String blank = """
                {"timezone":"","daily":{"time":["2026-12-04"]}}""";
        assertThat(respondForecast(blank).zone()).isEmpty();
    }

    @Test
    void anUnreadableTimeZoneIsAnEmptyZoneAndTheDaysAreStillDelivered() {
        String body = """
                {"timezone":"Nowhere/Unreadable_Zone","daily":{"time":["2026-12-04"],"weather_code":[3]}}""";

        ObservedForecast forecast = respondForecast(body);

        assertThat(forecast.zone()).isEqualTo(Optional.empty());
        assertThat(forecast.days()).hasSize(1);
        assertThat(forecast.days().getFirst().weatherCode()).isEqualTo(3);
    }

    @Test
    void withoutDaysThereIsNoZoneEither() {
        ObservedForecast forecast = respondForecast("{}");

        assertThat(forecast.days()).isEmpty();
        assertThat(forecast.zone()).isEmpty();
    }
}
