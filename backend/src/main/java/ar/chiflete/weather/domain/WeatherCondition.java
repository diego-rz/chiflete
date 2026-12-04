package ar.chiflete.weather.domain;

import java.util.Optional;

/**
 * Categoría de la condición meteorológica observada (003, FR-003). Agrupa los códigos WMO que
 * usa el proveedor según research R3; cualquier otro código cuenta como no informado (FR-004).
 */
public enum WeatherCondition {
    CLEAR,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    SNOW,
    THUNDERSTORM;

    public static Optional<WeatherCondition> fromWmoCode(Integer code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(switch (code) {
            case 0, 1 -> CLEAR;
            case 2 -> PARTLY_CLOUDY;
            case 3 -> CLOUDY;
            case 45, 48 -> FOG;
            case 51, 53, 55, 56, 57 -> DRIZZLE;
            case 61, 63, 65, 66, 67, 80, 81, 82 -> RAIN;
            case 71, 73, 75, 77, 85, 86 -> SNOW;
            case 95, 96, 99 -> THUNDERSTORM;
            default -> null;
        });
    }
}
