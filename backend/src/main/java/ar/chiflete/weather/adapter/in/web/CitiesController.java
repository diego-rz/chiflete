package ar.chiflete.weather.adapter.in.web;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import ar.chiflete.weather.adapter.in.web.api.CitiesApi;
import ar.chiflete.weather.adapter.in.web.api.WeatherApi;
import ar.chiflete.weather.adapter.in.web.model.City;
import ar.chiflete.weather.adapter.in.web.model.CitySearchPage;
import ar.chiflete.weather.adapter.in.web.model.CurrentWeather;
import ar.chiflete.weather.adapter.in.web.model.DailyForecast;
import ar.chiflete.weather.adapter.in.web.model.ForecastDay;
import ar.chiflete.weather.adapter.in.web.model.MeasurementSystem;
import ar.chiflete.weather.adapter.in.web.model.NearestCity;
import ar.chiflete.weather.adapter.in.web.model.UserLocation;
import ar.chiflete.weather.adapter.in.web.model.WeatherCondition;
import ar.chiflete.weather.application.port.in.FindNearestCity;
import ar.chiflete.weather.application.port.in.GetCurrentWeather;
import ar.chiflete.weather.application.port.in.GetDailyForecast;
import ar.chiflete.weather.application.port.in.SearchCities;
import ar.chiflete.weather.domain.SearchPage;

/**
 * Implementa las interfaces generadas desde contract/openapi.yaml (Principio I) y traduce el
 * dominio a los modelos del contrato. Los datos ausentes quedan en {@code null} y Jackson los
 * omite ({@code spring.jackson.default-property-inclusion=non_null}).
 */
@RestController
public class CitiesController implements CitiesApi, WeatherApi {

    private final SearchCities searchCities;
    private final GetCurrentWeather getCurrentWeather;
    private final FindNearestCity findNearestCity;
    private final GetDailyForecast getDailyForecast;

    /** Amanecer y atardecer en hora local de la ciudad, 24 h (contrato 1.3.0). */
    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm");

    public CitiesController(SearchCities searchCities, GetCurrentWeather getCurrentWeather,
            FindNearestCity findNearestCity, GetDailyForecast getDailyForecast) {
        this.searchCities = searchCities;
        this.getCurrentWeather = getCurrentWeather;
        this.findNearestCity = findNearestCity;
        this.getDailyForecast = getDailyForecast;
    }

    @Override
    public ResponseEntity<CitySearchPage> searchCities(String query, Integer offset, Integer limit) {
        SearchPage page = searchCities.search(query, offset, limit);
        CitySearchPage body = new CitySearchPage(page.items().stream().map(CitiesController::toModel).toList(),
                page.hasMore());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<CurrentWeather> getCurrentWeather(Double latitude, Double longitude) {
        ar.chiflete.weather.domain.CurrentWeather weather = getCurrentWeather.current(latitude, longitude);
        CurrentWeather body = new CurrentWeather(MeasurementSystem.fromValue(weather.measurementSystem().name()),
                weather.stale());
        body.setObservedAt(weather.observedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
        body.setTemperature(weather.temperature().orElse(null));
        body.setPrecipitation(weather.precipitation().orElse(null));
        body.setWindSpeed(weather.windSpeed().orElse(null));
        body.setWindDirection(weather.windDirection().orElse(null));
        body.setRelativeHumidity(weather.relativeHumidity().orElse(null));
        body.setPressure(weather.pressure().orElse(null));
        body.setVisibility(weather.visibility().orElse(null));
        // 003: se omiten si no se conocen (Jackson non_null), igual que el resto de los datos.
        body.setCondition(weather.condition().map(c -> WeatherCondition.fromValue(c.name())).orElse(null));
        body.setIsDay(weather.isDay().orElse(null));
        return ResponseEntity.ok(body);
    }

    /**
     * Pronóstico diario (004) con las coordenadas de la ciudad. Las fechas y las horas ya son
     * locales de la ciudad y se envían tal cual, sin zona horaria (research R2).
     */
    @Override
    public ResponseEntity<DailyForecast> getDailyForecast(Double latitude, Double longitude) {
        ar.chiflete.weather.domain.DailyForecast forecast = getDailyForecast.daily(latitude, longitude);
        DailyForecast body = new DailyForecast(MeasurementSystem.fromValue(forecast.measurementSystem().name()),
                forecast.days().stream().map(CitiesController::toModel).toList());
        return ResponseEntity.ok(body);
    }

    private static ForecastDay toModel(ar.chiflete.weather.domain.ForecastDay day) {
        ForecastDay model = new ForecastDay(day.date());
        model.setCondition(day.condition().map(c -> WeatherCondition.fromValue(c.name())).orElse(null));
        model.setTemperatureMax(day.temperatureMax().orElse(null));
        model.setTemperatureMin(day.temperatureMin().orElse(null));
        model.setPrecipitationProbability(day.precipitationProbability().orElse(null));
        model.setWindSpeedMax(day.windSpeedMax().orElse(null));
        model.setWindDirection(day.windDirection().orElse(null));
        model.setUvIndex(day.uvIndex().orElse(null));
        model.setSunrise(day.sunrise().map(HOUR_MINUTE::format).orElse(null));
        model.setSunset(day.sunset().map(HOUR_MINUTE::format).orElse(null));
        return model;
    }

    /**
     * Ciudad más cercana a la ubicación del usuario (002). La ubicación llega en el cuerpo, no en la
     * URL, y no se registra (FR-020).
     */
    @Override
    public ResponseEntity<NearestCity> findNearestCity(UserLocation userLocation) {
        if (userLocation == null || userLocation.getLatitude() == null || userLocation.getLongitude() == null) {
            throw new IllegalArgumentException("location required");
        }
        ar.chiflete.weather.domain.NearestCity nearest = findNearestCity
                .find(userLocation.getLatitude(), userLocation.getLongitude())
                .orElseThrow(NoCityFoundException::new);
        return ResponseEntity.ok(new NearestCity(toModel(nearest.city()), nearest.distance()));
    }

    private static City toModel(ar.chiflete.weather.domain.City city) {
        City model = new City(city.id(), city.name(), city.latitude(), city.longitude());
        model.setProvince(city.province());
        model.setCountry(city.country());
        return model;
    }
}
