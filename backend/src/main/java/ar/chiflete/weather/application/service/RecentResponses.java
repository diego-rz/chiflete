package ar.chiflete.weather.application.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import ar.chiflete.weather.domain.CityCoordinates;

/**
 * Respuestas correctas guardadas en memoria por ciudad (005, FR-013, FR-060 a FR-064, research R5).
 * Una instancia por tipo de dato: el tipo es parte de la clave (FR-060).
 *
 * <ul>
 *   <li>Vigencia: {@code 0 ≤ ahora − obtenida < 5 min}. Se cuenta desde que respondió el proveedor y
 *       servir no la prolonga (FR-061). Una edad negativa, por un reloj que retrocede, es una respuesta
 *       vencida.
 *   <li>Máximo 1 000. Al llegar a él se descarta la obtenida hace más tiempo, no la de último uso
 *       (FR-064): el mapa conserva el orden de obtención y guardar de nuevo una clave la hace la más
 *       reciente.
 *   <li>Solo guarda lo que se le entrega: quien llama decide qué (nunca fallos ni rechazos, FR-063).
 *       La clave son las coordenadas de la ciudad, nunca el texto buscado ni la ubicación del usuario
 *       (FR-062, FR-070).
 * </ul>
 *
 * <p>Seguro entre hilos con un cerrojo y sin entrada ni salida dentro. Dos consultas simultáneas de una
 * ciudad sin respuesta guardada llaman las dos al proveedor: no se agrupan.
 */
public class RecentResponses<V> {

    /** Cuánto tiempo se sirve una respuesta desde que la entregó el proveedor (FR-061). */
    public static final Duration VALIDITY = Duration.ofMinutes(5);

    /** Máximo de respuestas guardadas por tipo de dato (FR-064). */
    public static final int CAPACITY = 1000;

    private record Entry<V>(V value, Instant obtainedAt) {
    }

    private final Clock clock;
    private final int capacity;
    private final Map<CityCoordinates, Entry<V>> entries = new LinkedHashMap<>();

    public RecentResponses(Clock clock) {
        this(clock, CAPACITY);
    }

    RecentResponses(Clock clock, int capacity) {
        this.clock = clock;
        this.capacity = capacity;
    }

    /** La respuesta vigente de la ciudad, si la hay. Una vencida se libera. */
    public synchronized Optional<V> find(CityCoordinates city) {
        Entry<V> entry = entries.get(city);
        if (entry == null) {
            return Optional.empty();
        }
        Duration age = Duration.between(entry.obtainedAt(), clock.instant());
        if (age.isNegative() || age.compareTo(VALIDITY) >= 0) {
            entries.remove(city);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    /** Guarda la respuesta que el proveedor acaba de entregar, obtenida en este instante. */
    public synchronized void put(CityCoordinates city, V value) {
        // Se quita antes: la clave actualizada pasa a ser la más reciente y no se descarta nada más.
        entries.remove(city);
        if (entries.size() >= capacity) {
            Iterator<CityCoordinates> oldest = entries.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        entries.put(city, new Entry<>(value, clock.instant()));
    }

    public synchronized int size() {
        return entries.size();
    }
}
