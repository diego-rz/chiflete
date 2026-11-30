package ar.chiflete.weather.domain;

/**
 * Ubicación aproximada del usuario (data-model.md). Al construirse se valida y se redondea cada
 * coordenada a 2 decimales (~1 km) con el mismo redondeo que el navegador, de modo que nada aguas
 * abajo la use con más precisión aunque un cliente no la reduzca (FR-018, research R7).
 *
 * <p>Nunca se registra ni se guarda (FR-019, FR-020): por eso los mensajes de error no repiten los
 * valores recibidos.
 */
public record UserLocation(double latitude, double longitude) {

    public UserLocation {
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("location out of range");
        }
        latitude = round(latitude);
        longitude = round(longitude);
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
