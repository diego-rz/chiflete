package ar.chiflete.weather.application.port.out;

import java.util.OptionalInt;

/**
 * El proveedor de datos no está disponible o respondió con error. No lleva mensaje ni causa: los
 * del cliente HTTP incluyen la URL (con el texto buscado, la ubicación o la credencial) y el
 * motivo del proveedor (FR-023, Principio V).
 *
 * <p>Puede llevar el código numérico de error del proveedor (en GeoNames, p. ej. 18 = cupo diario
 * agotado, 10 = credencial inválida), que no es un dato del usuario y se registra para el
 * diagnóstico (002, research R2).
 */
public class ProviderUnavailableException extends RuntimeException {

    private final Integer providerStatus;

    public ProviderUnavailableException() {
        this(null);
    }

    public ProviderUnavailableException(Integer providerStatus) {
        super(null, null, false, false);
        this.providerStatus = providerStatus;
    }

    public OptionalInt providerStatus() {
        return providerStatus == null ? OptionalInt.empty() : OptionalInt.of(providerStatus);
    }
}
