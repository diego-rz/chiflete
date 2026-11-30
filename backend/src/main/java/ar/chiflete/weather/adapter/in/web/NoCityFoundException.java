package ar.chiflete.weather.adapter.in.web;

/**
 * No hay ninguna ciudad a 300 km o menos de la ubicación (002, FR-011b). Se responde
 * {@code 404 NO_CITY_FOUND}. Sin mensaje ni causa.
 */
class NoCityFoundException extends RuntimeException {

    NoCityFoundException() {
        super(null, null, false, false);
    }
}
