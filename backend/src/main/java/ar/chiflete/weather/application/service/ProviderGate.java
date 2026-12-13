package ar.chiflete.weather.application.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import ar.chiflete.weather.application.port.out.BusyReason;
import ar.chiflete.weather.application.port.out.Provider;
import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderQuotaExhaustedException;

/**
 * Topes y pausas del uso de los proveedores (005, FR-001 a FR-008, research R1, ADR 0005).
 *
 * <p>Por proveedor lleva el consumo <b>en curso</b> (reservado y sin terminar), una cola por período
 * de consumos <b>terminados</b> {@code (instante del final, cantidad)} con su suma, y el final de la
 * pausa. {@link #acquire} admite una petición solo si, en todos los períodos de todos los
 * proveedores que necesita, {@code en curso + terminados dentro del período + cantidad ≤ tope}: o
 * se reserva el consumo completo o nada.
 *
 * <ul>
 *   <li>Un consumo en curso no caduca: su período empieza cuando termina la llamada. Así el tope se
 *       cumple tanto si el proveedor cuenta la llamada al empezar, al terminar o entre medias.
 *   <li>Toda reserva se cierra ({@link Reservation} es {@link AutoCloseable}); lo que no llegó a
 *       llamar también cuenta, desde el cierre. No se devuelve consumo.
 *   <li>Todo ocurre bajo un único cerrojo y sin E/S dentro de él: la llamada al proveedor va fuera.
 * </ul>
 *
 * <p>El tiempo sale del {@link Clock} inyectado. Si el reloj retrocede, el final de un consumo nunca
 * es anterior al último anotado, así que la ventana se alarga y no se acorta.
 */
public final class ProviderGate {

    /** Pausa cuando el proveedor indica que se agotó el cupo por minuto (FR-005). */
    static final Duration MINUTE_PAUSE = Duration.ofSeconds(60);

    /** Pausa en cualquier otro caso de cupo agotado (FR-005). */
    static final Duration QUOTA_PAUSE = Duration.ofMinutes(15);

    private final Clock clock;
    private final Map<Provider, State> states = new EnumMap<>(Provider.class);
    private final Object lock = new Object();

    public ProviderGate(Map<Provider, ProviderLimits> limits, Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        for (Provider provider : Provider.values()) {
            ProviderLimits providerLimits = limits.get(provider);
            if (providerLimits == null) {
                throw new IllegalArgumentException("limits are required for every provider");
            }
            states.put(provider, new State(providerLimits));
        }
    }

    /**
     * Reserva, de una vez, el consumo de una llamada a cada proveedor indicado (en ese orden de
     * preferencia al informar cuál satura). Si alguno está en pausa responde
     * {@link BusyReason#QUOTA_EXHAUSTED} y, si pasaría de algún tope, {@link BusyReason#LIMIT_REACHED};
     * en los dos casos no anota nada.
     *
     * <p>El resultado se usa con {@code try-with-resources}: toda reserva se cierra.
     */
    public Reservation acquire(Provider... providers) {
        Map<Provider, Long> needed = new LinkedHashMap<>();
        for (Provider provider : providers) {
            needed.merge(provider, (long) provider.cost(), Long::sum);
        }
        synchronized (lock) {
            Instant now = clock.instant();
            for (Map.Entry<Provider, Long> entry : needed.entrySet()) {
                State state = states.get(entry.getKey());
                if (state.isPaused(now)) {
                    throw new ProviderBusyException(entry.getKey(), BusyReason.QUOTA_EXHAUSTED);
                }
                state.prune(now);
                if (!state.admits(entry.getValue())) {
                    throw new ProviderBusyException(entry.getKey(), BusyReason.LIMIT_REACHED);
                }
            }
            needed.forEach((provider, amount) -> states.get(provider).inFlight += amount);
            return new Reservation(needed);
        }
    }

    /** Reserva y llama a un solo proveedor, y cierra la reserva pase lo que pase. */
    public <T> T call(Provider provider, Supplier<T> call) {
        try (Reservation reservation = acquire(provider)) {
            return reservation.call(provider, call);
        }
    }

    /** Consumo reservado y todavía sin terminar. Se cierra con {@link #close()}. */
    public final class Reservation implements AutoCloseable {

        /** Consumo reservado de cada proveedor que aún no se ha llamado ni cerrado. */
        private final Map<Provider, Long> pending;

        private Reservation(Map<Provider, Long> reserved) {
            this.pending = new EnumMap<>(Provider.class);
            this.pending.putAll(reserved);
        }

        /**
         * Hace la llamada a {@code provider}, que debió reservarse, fuera del cerrojo. Al acabar de
         * cualquier forma (éxito, excepción o {@link Error}) su consumo pasa de en curso a terminado
         * con el instante actual. Si en ese momento el proveedor está en pausa no se llama y se
         * responde {@link BusyReason#QUOTA_EXHAUSTED}; si la llamada lanza
         * {@link ProviderQuotaExhaustedException}, se inicia la pausa y se responde igual.
         */
        public <T> T call(Provider provider, Supplier<T> call) {
            long amount = provider.cost();
            synchronized (lock) {
                Long left = pending.get(provider);
                if (left == null || left < amount) {
                    throw new IllegalStateException("no reserved call left for the provider");
                }
                if (states.get(provider).isPaused(clock.instant())) {
                    // La reserva sigue abierta: su consumo se termina al cerrarla.
                    throw new ProviderBusyException(provider, BusyReason.QUOTA_EXHAUSTED);
                }
                pending.put(provider, left - amount);
            }
            try {
                return call.get();
            } catch (ProviderQuotaExhaustedException notice) {
                synchronized (lock) {
                    states.get(provider).pauseUntilAtLeast(
                            clock.instant().plus(notice.perMinute() ? MINUTE_PAUSE : QUOTA_PAUSE));
                }
                throw new ProviderBusyException(provider, BusyReason.QUOTA_EXHAUSTED);
            } finally {
                synchronized (lock) {
                    states.get(provider).finish(clock.instant(), amount);
                }
            }
        }

        /** Termina los consumos que no llegaron a llamar. Repetirlo no tiene efecto. */
        @Override
        public void close() {
            synchronized (lock) {
                Instant now = clock.instant();
                pending.forEach((provider, amount) -> {
                    if (amount > 0) {
                        states.get(provider).finish(now, amount);
                    }
                });
                pending.clear();
            }
        }
    }

    /** Estado de un proveedor. Solo se toca con {@code lock} tomado. */
    private static final class State {

        private final List<Window> windows = new ArrayList<>();
        private long inFlight;
        private Instant pausedUntil;
        private Instant lastEnd = Instant.MIN;

        State(ProviderLimits limits) {
            for (ProviderLimits.Limit limit : limits.limits()) {
                windows.add(new Window(limit.period(), limit.max()));
            }
        }

        boolean isPaused(Instant now) {
            return pausedUntil != null && now.isBefore(pausedUntil);
        }

        /** Conserva el final más lejano si ya había una pausa. */
        void pauseUntilAtLeast(Instant end) {
            if (pausedUntil == null || end.isAfter(pausedUntil)) {
                pausedUntil = end;
            }
        }

        void prune(Instant now) {
            for (Window window : windows) {
                window.prune(now);
            }
        }

        boolean admits(long amount) {
            for (Window window : windows) {
                if (inFlight + window.sum + amount > window.max) {
                    return false;
                }
            }
            return true;
        }

        /** Pasa {@code amount} de en curso a terminado; el final nunca es anterior al último anotado. */
        void finish(Instant now, long amount) {
            Instant end = now.isBefore(lastEnd) ? lastEnd : now;
            lastEnd = end;
            inFlight -= amount;
            for (Window window : windows) {
                window.prune(end);
                window.add(end, amount);
            }
        }
    }

    /** Consumos terminados dentro de un período, en orden de final, con su suma. */
    private static final class Window {

        private record Entry(Instant end, long amount) {
        }

        private final Duration period;
        private final long max;
        private final ArrayDeque<Entry> finished = new ArrayDeque<>();
        private long sum;

        Window(Duration period, long max) {
            this.period = period;
            this.max = max;
        }

        /** Descarta los que ya salieron del período: cuenta mientras {@code ahora − final < período}. */
        void prune(Instant now) {
            for (Entry first = finished.peekFirst();
                    first != null && Duration.between(first.end(), now).compareTo(period) >= 0;
                    first = finished.peekFirst()) {
                sum -= first.amount();
                finished.pollFirst();
            }
        }

        void add(Instant end, long amount) {
            finished.addLast(new Entry(end, amount));
            sum += amount;
        }
    }
}
