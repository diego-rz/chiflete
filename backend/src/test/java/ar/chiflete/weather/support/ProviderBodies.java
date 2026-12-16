package ar.chiflete.weather.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Respuestas de Open-Meteo que se generan con la hora del reloj de pruebas a partir de las capturas
 * reales de {@code src/test/resources/openmeteo}, para las pruebas de respuestas guardadas (005, US8):
 * una respuesta guardada depende del instante de la observación (FR-067, FR-068) y de la fecha local de
 * la ciudad (FR-066), y las capturas tienen fechas fijas del pasado. Solo cambian esos datos y la zona;
 * el resto es lo capturado. No hay datos de ninguna persona ni credenciales.
 */
public final class ProviderBodies {

    /** Segundos Unix de la observación de {@code forecast-cordoba.json}. */
    private static final String CAPTURED_OBSERVATION = "1794240000";
    /** Las siete fechas de {@code daily-cordoba.json}, del 4 al 10 de diciembre de 2026. */
    private static final String[] CAPTURED_DAYS = {"2026-12-04", "2026-12-05", "2026-12-06", "2026-12-07",
            "2026-12-08", "2026-12-09", "2026-12-10"};
    private static final String CAPTURED_ZONE = "America/Argentina/Cordoba";

    private ProviderBodies() {
    }

    /** El clima actual de Córdoba con la observación hecha en {@code observedAt} (segundos enteros). */
    public static String weather(Instant observedAt) {
        return resource("/openmeteo/forecast-cordoba.json")
                .replace(CAPTURED_OBSERVATION, Long.toString(observedAt.getEpochSecond()));
    }

    /** El clima actual de Córdoba observado {@code age} antes de {@code now}. */
    public static String weather(Instant now, Duration age) {
        return weather(now.minus(age));
    }

    /**
     * El pronóstico de 7 días en la zona {@code zone}: el primer día es la fecha local en {@code zone} del
     * instante {@code now}, como entrega el proveedor con {@code timezone=auto}.
     */
    public static String forecast(ZoneId zone, Instant now) {
        return withDays(zone, now).replace("\"timezone\":\"" + CAPTURED_ZONE + "\"", "\"timezone\":\"" + zone.getId() + "\"");
    }

    /** El mismo pronóstico sin el campo {@code timezone}: la zona de la ciudad no se conoce. */
    public static String forecastWithoutZone(ZoneId zone, Instant now) {
        return withDays(zone, now).replace("\"timezone\":\"" + CAPTURED_ZONE + "\",", "");
    }

    /** El mismo pronóstico con una zona que no existe: la zona de la ciudad es ilegible. */
    public static String forecastWithUnreadableZone(ZoneId zone, Instant now) {
        return withDays(zone, now).replace("\"timezone\":\"" + CAPTURED_ZONE + "\"",
                "\"timezone\":\"Nowhere/Unreadable_Zone\"");
    }

    /** Un pronóstico sin ningún día. */
    public static String emptyForecast() {
        return resource("/openmeteo/daily-empty.json");
    }

    private static String withDays(ZoneId zone, Instant now) {
        LocalDate first = now.atZone(zone).toLocalDate();
        String body = resource("/openmeteo/daily-cordoba.json");
        // Con marcas intermedias: una fecha nueva puede coincidir con otra capturada.
        for (int i = 0; i < CAPTURED_DAYS.length; i++) {
            body = body.replace(CAPTURED_DAYS[i], "@DAY" + i + "@");
        }
        for (int i = 0; i < CAPTURED_DAYS.length; i++) {
            body = body.replace("@DAY" + i + "@", first.plusDays(i).toString());
        }
        return body;
    }

    private static String resource(String name) {
        try (InputStream in = ProviderBodies.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Falta la fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer la fixture " + name, e);
        }
    }
}
