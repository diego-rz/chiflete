package ar.chiflete.weather.application.service;

import java.time.Duration;
import java.util.List;

/**
 * Topes de un proveedor: una lista de {@code (período, máximo)} (005, FR-001, FR-002). El máximo es
 * un entero positivo, en la unidad en que el proveedor mide su cupo.
 */
public record ProviderLimits(List<Limit> limits) {

    public ProviderLimits {
        limits = List.copyOf(limits);
        if (limits.isEmpty()) {
            throw new IllegalArgumentException("at least one limit is required");
        }
    }

    /** Como mucho {@code max} en cualquier período de duración {@code period}. */
    public record Limit(Duration period, int max) {

        public Limit {
            if (period.isZero() || period.isNegative()) {
                throw new IllegalArgumentException("period must be positive");
            }
            if (max <= 0) {
                throw new IllegalArgumentException("limit must be a positive integer");
            }
        }
    }
}
