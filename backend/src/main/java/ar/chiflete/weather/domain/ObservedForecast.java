package ar.chiflete.weather.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Lo que entrega el proveedor del pronóstico: los días y la zona horaria de la ciudad ({@code timezone}
 * de la respuesta), que está vacía si falta o es ilegible (005, FR-066). La zona permite saber si el
 * primer día sigue siendo la fecha local de la ciudad, y por tanto si el pronóstico puede guardarse.
 */
public record ObservedForecast(List<DailyObservation> days, Optional<ZoneId> zone) {

    public ObservedForecast {
        days = List.copyOf(days);
    }

    /**
     * El primer día es la fecha local de la ciudad en {@code now}. Es falso sin días o sin zona
     * legible: en ese caso no se sabe cuándo cambia el día y no se puede guardar (FR-066).
     */
    public boolean startsToday(Instant now) {
        if (days.isEmpty() || zone.isEmpty()) {
            return false;
        }
        // La fecha se saca del instante y la zona de la ciudad: la zona del reloj no interviene.
        return days.getFirst().date().equals(now.atZone(zone.get()).toLocalDate());
    }
}
