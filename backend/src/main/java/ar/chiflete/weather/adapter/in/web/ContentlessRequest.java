package ar.chiflete.weather.adapter.in.web;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * Una petición vista sin contenido (005, FR-081): lo que declare o envíe el cliente no se lee, no se
 * interpreta y no se acumula, porque las operaciones que la reciben no lo aceptan. Quien la use ve un
 * flujo vacío, sin tipo ni tamaño de contenido y sin la cabecera {@code Transfer-Encoding}, de modo que
 * nada detrás (el lector de parámetros, un convertidor de mensajes) espera lo que no va a llegar.
 *
 * <p>Los parámetros de la consulta no se tocan: el contenedor solo lee el contenido para los métodos
 * con cuerpo, que esta petición no tiene.
 */
final class ContentlessRequest extends HttpServletRequestWrapper {

    private static final Set<String> CONTENT_HEADERS = Set.of("content-length", "content-type",
            "transfer-encoding", "content-encoding", "expect");

    ContentlessRequest(HttpServletRequest request) {
        super(request);
    }

    @Override
    public int getContentLength() {
        return 0;
    }

    @Override
    public long getContentLengthLong() {
        return 0;
    }

    @Override
    public String getContentType() {
        return null;
    }

    @Override
    public String getCharacterEncoding() {
        return null;
    }

    @Override
    public String getHeader(String name) {
        return isContentHeader(name) ? null : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        return isContentHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                .filter(name -> !isContentHeader(name)).toList());
    }

    @Override
    public ServletInputStream getInputStream() {
        return EmptyStream.INSTANCE;
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new StringReader(""));
    }

    private static boolean isContentHeader(String name) {
        return name != null && CONTENT_HEADERS.contains(name.toLowerCase(Locale.ROOT));
    }

    private static final class EmptyStream extends ServletInputStream {

        static final EmptyStream INSTANCE = new EmptyStream();

        @Override
        public int read() {
            return -1;
        }

        @Override
        public boolean isFinished() {
            return true;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            // Sin contenido no hay nada que avisar.
        }
    }
}
