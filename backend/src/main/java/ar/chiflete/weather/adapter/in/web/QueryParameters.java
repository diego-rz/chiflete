package ar.chiflete.weather.adapter.in.web;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import ar.chiflete.weather.adapter.in.web.api.CitiesApi;
import ar.chiflete.weather.adapter.in.web.api.WeatherApi;

/**
 * Lectura y comprobación de los parámetros de consulta en crudo (005, FR-023, FR-024, FR-079,
 * research R9).
 *
 * <p>Se decodifican aquí, antes de que Spring o el contenedor los lean, por tres motivos: la
 * conversión de Spring admite formas que el contrato no admite ({@code +1}, {@code 1e1}, un valor vacío
 * que toma el valor por omisión); el contenedor ignora y registra el parámetro de codificación no válida,
 * y su registro repetiría lo que envió el cliente; y la codificación se decide en un momento distinto
 * según la operación (después de la lectura acotada en la que recibe contenido).
 *
 * <p>Todos los fallos son {@link IllegalArgumentException} sin mensaje: nunca repiten un valor recibido.
 */
final class QueryParameters {

    /** Coordenada: signo opcional, dígitos y, si la hay, parte decimal con punto (FR-023). */
    private static final Pattern COORDINATE = Pattern.compile("[+-]?\\d+(\\.\\d+)?");
    /** Entero decimal sin signo (FR-024). El rango lo decide el dominio. */
    private static final Pattern INTEGER = Pattern.compile("\\d+");

    private QueryParameters() {
    }

    /**
     * Comprueba la codificación de la consulta de cualquier operación (FR-079): cada {@code %} lleva
     * dos dígitos hexadecimales y los bytes decodificados son UTF-8 válido.
     */
    static Map<String, List<String>> decode(String rawQuery) {
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return parameters;
        }
        for (String pair : rawQuery.split("&", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String name = decodeComponent(equals < 0 ? pair : pair.substring(0, equals));
            String value = equals < 0 ? "" : decodeComponent(pair.substring(equals + 1));
            parameters.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
        }
        return parameters;
    }

    /** La codificación y el formato de los parámetros de una operación de lectura (FR-023, FR-024, FR-079). */
    static void validate(String path, String rawQuery) {
        Map<String, List<String>> parameters = decode(rawQuery);
        if (path.equals(CitiesApi.PATH_SEARCH_CITIES)) {
            require(parameters, "offset", INTEGER);
            require(parameters, "limit", INTEGER);
        } else if (path.equals(WeatherApi.PATH_GET_CURRENT_WEATHER) || path.equals(WeatherApi.PATH_GET_DAILY_FORECAST)) {
            require(parameters, "latitude", COORDINATE);
            require(parameters, "longitude", COORDINATE);
        }
    }

    /** Todos los valores del parámetro, si viene, cumplen el formato. Un parámetro ausente lo decide cada operación. */
    private static void require(Map<String, List<String>> parameters, String name, Pattern format) {
        for (String value : parameters.getOrDefault(name, List.of())) {
            if (!format.matcher(value).matches()) {
                throw new IllegalArgumentException("invalid parameter");
            }
        }
    }

    /** Valor de un dígito hexadecimal ASCII, o -1 (los dígitos de otros alfabetos no valen). */
    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static String decodeComponent(String raw) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '%') {
                int high = i + 1 < raw.length() ? hexValue(raw.charAt(i + 1)) : -1;
                int low = i + 2 < raw.length() ? hexValue(raw.charAt(i + 2)) : -1;
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException("invalid encoding");
                }
                bytes.write(high * 16 + low);
                i += 2;
            } else if (c == '+') {
                bytes.write(' ');
            } else if (c < 0x80) {
                bytes.write(c);
            } else {
                // Un carácter sin codificar fuera de ASCII: el contenedor ya lo rechaza; aquí también.
                throw new IllegalArgumentException("invalid encoding");
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("invalid encoding");
        }
    }
}
