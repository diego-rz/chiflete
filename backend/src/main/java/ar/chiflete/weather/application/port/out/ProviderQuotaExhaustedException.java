package ar.chiflete.weather.application.port.out;

/**
 * El proveedor informó que su cupo está agotado (005, FR-005). La lanza un adaptador y solo la ve
 * {@code ProviderGate}, que inicia la pausa y responde con {@link ProviderBusyException}.
 *
 * <p>No lleva mensaje ni causa: el texto del proveedor y la URL (con el texto buscado, la
 * ubicación o la credencial) no deben llegar a ningún registro ni respuesta.
 */
public class ProviderQuotaExhaustedException extends RuntimeException {

    private final boolean perMinute;

    /** @param perMinute {@code true} si el proveedor indica que se agotó el cupo por minuto */
    public ProviderQuotaExhaustedException(boolean perMinute) {
        super(null, null, false, false);
        this.perMinute = perMinute;
    }

    public boolean perMinute() {
        return perMinute;
    }
}
