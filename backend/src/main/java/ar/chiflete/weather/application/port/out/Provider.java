package ar.chiflete.weather.application.port.out;

/**
 * Los proveedores externos que tienen un cupo propio (005, ADR 0005). {@code cost} es lo que gasta
 * cada llamada en la unidad en que el proveedor mide su cupo: una llamada en Open-Meteo y tres
 * créditos en GeoNames.
 */
public enum Provider {

    OPEN_METEO(1),
    GEONAMES(3);

    private final int cost;

    Provider(int cost) {
        this.cost = cost;
    }

    /** Consumo de cada llamada, en la unidad del cupo del proveedor. */
    public int cost() {
        return cost;
    }
}
