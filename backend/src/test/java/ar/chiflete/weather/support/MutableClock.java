package ar.chiflete.weather.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reloj de pruebas que solo avanza cuando la prueba (o un proveedor simulado) lo pide. Permite
 * comprobar topes, pausas y vigencias sin esperar y sin márgenes de tiempo (005, convenciones de
 * tasks.md). Es seguro entre hilos.
 */
public final class MutableClock extends Clock {

    private final AtomicLong epochNanos;

    public MutableClock(Instant start) {
        this.epochNanos = new AtomicLong(toNanos(start));
    }

    /** Avanza el reloj; un valor negativo lo retrocede. */
    public void advance(Duration amount) {
        epochNanos.addAndGet(amount.toNanos());
    }

    /** Lo lleva a {@code target} solo si todavía no lo ha pasado, de forma atómica. */
    public void advanceToAtLeast(Instant target) {
        long wanted = toNanos(target);
        epochNanos.accumulateAndGet(wanted, Math::max);
    }

    public void set(Instant instant) {
        epochNanos.set(toNanos(instant));
    }

    @Override
    public Instant instant() {
        long nanos = epochNanos.get();
        return Instant.ofEpochSecond(Math.floorDiv(nanos, 1_000_000_000L), Math.floorMod(nanos, 1_000_000_000L));
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        // La zona no cambia el instante: las pruebas trabajan siempre en UTC.
        return this;
    }

    private static long toNanos(Instant instant) {
        return Math.addExact(Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
    }
}
