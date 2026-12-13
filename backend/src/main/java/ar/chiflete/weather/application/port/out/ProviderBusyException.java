package ar.chiflete.weather.application.port.out;

import java.util.Objects;

/**
 * Una petición válida no se atiende porque el proveedor está saturado (005, FR-009): el tope propio
 * se alcanzó o el proveedor informó que su cupo está agotado. Se traduce a {@code 503 SERVICE_BUSY}.
 *
 * <p>No lleva mensaje ni causa, como el resto de las excepciones de puerto: solo el proveedor y el
 * motivo, que no son datos del usuario.
 */
public class ProviderBusyException extends RuntimeException {

    private final Provider provider;
    private final BusyReason reason;

    public ProviderBusyException(Provider provider, BusyReason reason) {
        super(null, null, false, false);
        this.provider = Objects.requireNonNull(provider);
        this.reason = Objects.requireNonNull(reason);
    }

    public Provider provider() {
        return provider;
    }

    public BusyReason reason() {
        return reason;
    }
}
