package ar.chiflete.weather.domain;

/**
 * Coordenadas de la ciudad consultada, nunca las del usuario: la clave de una respuesta guardada
 * (005, FR-060). La igualdad es por el valor numérico exacto, así que {@code 1}, {@code 1.0} y
 * {@code +1} son la misma coordenada y una diferencia mínima, otra. {@code -0.0} se normaliza a
 * {@code 0.0}, porque para {@link Double#equals(Object)} son distintos y para una persona no.
 */
public record CityCoordinates(double latitude, double longitude) {

    public CityCoordinates {
        // -0.0 + 0.0 = 0.0; cualquier otro valor no cambia.
        latitude = latitude + 0.0;
        longitude = longitude + 0.0;
    }
}
