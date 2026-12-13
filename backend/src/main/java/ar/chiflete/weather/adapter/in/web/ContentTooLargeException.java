package ar.chiflete.weather.adapter.in.web;

import java.io.IOException;

/**
 * El contenido de la petición superó el límite mientras se leía (FR-020). Sin mensaje ni causa: el
 * contenido es la ubicación del usuario y no debe llegar a ningún registro.
 */
class ContentTooLargeException extends IOException {

    ContentTooLargeException() {
        super();
    }

    /** Si la excepción, o alguna de sus causas, es un exceso de contenido (los lectores la envuelven). */
    static boolean isCausedBy(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof ContentTooLargeException) {
                return true;
            }
        }
        return false;
    }
}
