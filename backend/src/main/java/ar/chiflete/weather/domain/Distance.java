package ar.chiflete.weather.domain;

/**
 * Distancia en línea recta sobre la superficie terrestre, con la fórmula de haversine (research
 * R3). Sistema métrico: kilómetros con 1 decimal (Principio IX).
 */
public final class Distance {

    /** Radio terrestre medio, en km. */
    private static final double EARTH_RADIUS_KM = 6371.0088;

    private Distance() {
    }

    public static double kilometers(double latitude1, double longitude1, double latitude2, double longitude2) {
        double phi1 = Math.toRadians(latitude1);
        double phi2 = Math.toRadians(latitude2);
        double deltaPhi = Math.toRadians(latitude2 - latitude1);
        double deltaLambda = Math.toRadians(longitude2 - longitude1);
        double a = Math.pow(Math.sin(deltaPhi / 2), 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.pow(Math.sin(deltaLambda / 2), 2);
        double km = 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(a)));
        return Math.round(km * 10) / 10.0;
    }
}
