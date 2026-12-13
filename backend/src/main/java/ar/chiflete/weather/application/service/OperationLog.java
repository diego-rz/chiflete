package ar.chiflete.weather.application.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.spi.LoggingEventBuilder;

import ar.chiflete.weather.application.port.out.ProviderBusyException;
import ar.chiflete.weather.application.port.out.ProviderTimeoutException;
import ar.chiflete.weather.application.port.out.ProviderUnavailableException;
import ar.chiflete.weather.application.port.out.UsageMetrics;

/**
 * Una línea de log por petición con {@code operation}, {@code outcome}, {@code durationMs} y los
 * datos de contexto que se añadan (FR-028a). Si el proveedor falla, registra
 * {@code PROVIDER_ERROR} o {@code TIMEOUT} y propaga la excepción. Si la petición válida no se
 * atiende por saturación, registra {@code SERVICE_BUSY} con el proveedor y el motivo, la cuenta en
 * {@link UsageMetrics} y propaga la excepción (005, FR-054, FR-055).
 */
final class OperationLog {

    private final Logger log;
    private final String operation;
    private final UsageMetrics metrics;
    private final Map<String, Object> context = new LinkedHashMap<>();
    private final long startedNanos = System.nanoTime();

    private OperationLog(Logger log, String operation, UsageMetrics metrics) {
        this.log = log;
        this.operation = operation;
        this.metrics = metrics;
    }

    static OperationLog start(Logger log, String operation, UsageMetrics metrics) {
        return new OperationLog(log, operation, metrics);
    }

    OperationLog with(String key, Object value) {
        context.put(key, value);
        return this;
    }

    <T> T run(Supplier<T> providerCall) {
        try {
            return providerCall.get();
        } catch (ProviderBusyException e) {
            // Proveedor y motivo no son datos del usuario: el registro y la métrica los llevan (FR-054, FR-055).
            metrics.busy(e.provider(), e.reason());
            with("provider", e.provider().name()).with("reason", e.reason().name());
            finish("SERVICE_BUSY");
            throw e;
        } catch (ProviderTimeoutException e) {
            finish("TIMEOUT");
            throw e;
        } catch (ProviderUnavailableException e) {
            // Código de error del proveedor, si lo informó (002): no es un dato del usuario.
            e.providerStatus().ifPresent(status -> with("providerStatus", status));
            finish("PROVIDER_ERROR");
            throw e;
        }
    }

    void finish(String outcome) {
        LoggingEventBuilder event = "SUCCESS".equals(outcome) || "NO_RESULTS".equals(outcome)
                        || "NO_CITY".equals(outcome)
                ? log.atInfo()
                : log.atWarn();
        event = event.addKeyValue("operation", operation).addKeyValue("outcome", outcome);
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            event = event.addKeyValue(entry.getKey(), entry.getValue());
        }
        event.addKeyValue("durationMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos))
                .log("Operation completed");
    }
}
