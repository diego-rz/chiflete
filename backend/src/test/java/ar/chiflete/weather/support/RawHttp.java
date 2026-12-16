package ar.chiflete.weather.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cliente HTTP/1.1 mínimo sobre un {@code Socket}, para las pruebas que necesitan lo que un cliente
 * normal no deja hacer: declarar un tamaño y no enviarlo, enviar por partes sin tamaño o enviar
 * cientos de MB sin tenerlos en memoria (005, US2). Una conexión por petición ({@code Connection: close}).
 *
 * <p>No deja nada abierto: {@link #close()} cierra el socket y espera al hilo que escribe.
 */
public final class RawHttp implements AutoCloseable {

    /**
     * Respuesta leída: estado, cabeceras (nombres en minúsculas), cuerpo y cuánto tardó desde la apertura.
     *
     * @param headers una entrada por nombre; si la cabecera se repite, sus valores van unidos con {@code ", "}
     *        (RFC 9110), de modo que ninguno se pierde
     * @param headerValues cada valor tal como llegó, uno por línea y en orden: las repetidas no se funden
     */
    public record Response(int status, Map<String, String> headers, Map<String, List<String>> headerValues,
            String body, Duration elapsed) {

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        /** Los valores de una cabecera, uno por cada vez que apareció; vacío si no llegó. */
        public List<String> headerAll(String name) {
            return headerValues.getOrDefault(name.toLowerCase(Locale.ROOT), List.of());
        }
    }

    /**
     * Resultado de enviar un contenido en flujo.
     *
     * @param response la respuesta, o {@code null} si no llegó a tiempo
     * @param bytesWritten bytes de contenido que el cliente logró entregar al sistema operativo
     * @param completed {@code true} si se envió todo lo ofrecido
     */
    public record Streamed(Response response, long bytesWritten, boolean completed) {
    }

    private static final int PIECE = 64 * 1024;
    /** Contenido que se repite: espacios en blanco, que JSON admite antes del objeto y que nadie interpreta. */
    private static final byte[] BLANK = new byte[PIECE];

    static {
        Arrays.fill(BLANK, (byte) ' ');
    }

    private final Socket socket;
    private final long opened = System.nanoTime();
    private Thread writer;

    private RawHttp(Socket socket) {
        this.socket = socket;
    }

    public static RawHttp open(int port) {
        try {
            Socket socket = new Socket();
            socket.setTcpNoDelay(true);
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            return new RawHttp(socket);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo abrir la conexión con el servidor de pruebas", e);
        }
    }

    /**
     * La cabecera de una petición: línea de petición, {@code Host}, {@code Connection: close}, las
     * cabeceras dadas ({@code "Nombre: valor"}) y la línea en blanco final.
     */
    public static String head(String method, String path, String... headers) {
        StringBuilder head = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                .append("Host: localhost\r\nConnection: close\r\n");
        for (String header : headers) {
            head.append(header).append("\r\n");
        }
        return head.append("\r\n").toString();
    }

    public RawHttp send(String text) {
        return send(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    public RawHttp send(byte[] bytes) {
        try {
            OutputStream out = socket.getOutputStream();
            out.write(bytes);
            out.flush();
            return this;
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo escribir en la conexión", e);
        }
    }

    /** Lee la respuesta completa: hasta {@code Content-Length} o, si no lo hay, hasta que el servidor cierre. */
    public Response readResponse(Duration timeout) {
        return readResponse(timeout, false);
    }

    /**
     * Como {@link #readResponse(Duration)}; con {@code withoutBody} no espera cuerpo aunque la cabecera
     * declare uno: es la respuesta a un {@code HEAD}, que solo lleva cabeceras (RFC 9110, 9.3.2).
     * Una respuesta sin cuerpo por su estado (204, 304) ya se lee así.
     */
    public Response readResponse(Duration timeout, boolean withoutBody) {
        try {
            socket.setSoTimeout((int) timeout.toMillis());
            return parse(socket.getInputStream(), opened, withoutBody);
        } catch (SocketTimeoutException e) {
            throw new AssertionError("El servidor no respondió en " + timeout.toMillis() + " ms", e);
        } catch (IOException e) {
            throw new AssertionError("La conexión se cortó antes de recibir la respuesta: " + e, e);
        }
    }

    /**
     * Envía una petición con contenido en flujo y lee la respuesta a la vez, sin reservar el contenido
     * en memoria: {@code offered} bytes de espacios, de 64 KiB en 64 KiB, hasta que el servidor corte
     * la conexión o se terminen.
     *
     * <p>Si {@code chunked} es verdadero va por partes ({@code Transfer-Encoding: chunked}, sin
     * tamaño declarado); si no, la cabecera ya debe declarar {@code Content-Length}. Espera la
     * respuesta hasta {@code waitForResponse} y, una vez recibida, deja {@code grace} para que el
     * servidor corte lo que siga llegando. Pasado ese tiempo, cierra la conexión.
     */
    public Streamed stream(String head, boolean chunked, long offered, Duration waitForResponse, Duration grace) {
        send(head);
        AtomicLong written = new AtomicLong();
        AtomicBoolean completed = new AtomicBoolean();
        writer = Thread.ofPlatform().daemon().name("raw-http-writer").start(() -> {
            try {
                OutputStream out = socket.getOutputStream();
                long remaining = offered;
                while (remaining > 0) {
                    int size = (int) Math.min(PIECE, remaining);
                    if (chunked) {
                        out.write((Integer.toHexString(size) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
                    }
                    out.write(BLANK, 0, size);
                    if (chunked) {
                        out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
                    }
                    written.addAndGet(size);
                    remaining -= size;
                }
                if (chunked) {
                    out.write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                }
                out.flush();
                completed.set(true);
            } catch (IOException cut) {
                // El servidor cortó la conexión: es lo que se quiere comprobar.
            }
        });
        Response response = null;
        try {
            response = readResponse(waitForResponse);
        } catch (AssertionError noResponse) {
            // Se informa con response == null; la prueba decide si es un fallo.
        }
        try {
            writer.join(grace.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long accepted = written.get();
        boolean finished = completed.get();
        close();
        return new Streamed(response, accepted, finished);
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Ya estaba cerrado.
        }
        if (writer != null) {
            try {
                writer.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- Análisis de la respuesta ----

    private static Response parse(InputStream in, long opened, boolean withoutBody) throws IOException {
        String statusLine = readLine(in);
        if (statusLine == null || !statusLine.startsWith("HTTP/1.")) {
            throw new IOException("Sin línea de estado: " + statusLine);
        }
        int status = Integer.parseInt(statusLine.split(" ")[1]);
        Map<String, String> headers = new LinkedHashMap<>();
        Map<String, List<String>> headerValues = new LinkedHashMap<>();
        for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            headers.merge(name, value, (previous, next) -> previous + ", " + next);
            headerValues.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
        }
        byte[] body;
        String length = headers.get("content-length");
        String encoding = headers.get("transfer-encoding");
        if (withoutBody) {
            body = new byte[0];
        } else if (length != null) {
            body = in.readNBytes(Integer.parseInt(length));
        } else if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("chunked")) {
            body = readChunked(in);
        } else if (status == 204 || status == 304 || (status >= 100 && status < 200)) {
            body = new byte[0];
        } else {
            body = in.readAllBytes();
        }
        return new Response(status, headers, headerValues, new String(body, StandardCharsets.UTF_8),
                Duration.ofNanos(System.nanoTime() - opened));
    }

    private static byte[] readChunked(InputStream in) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            String size = readLine(in);
            int length = Integer.parseInt(size.split(";")[0].trim(), 16);
            if (length == 0) {
                readLine(in);
                return body.toByteArray();
            }
            body.write(in.readNBytes(length));
            readLine(in);
        }
    }

    private static String readLine(InputStream in) throws IOException {
        List<Byte> bytes = new ArrayList<>();
        for (int b = in.read(); b != -1; b = in.read()) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                bytes.add((byte) b);
            }
        }
        if (bytes.isEmpty()) {
            return "";
        }
        byte[] raw = new byte[bytes.size()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = bytes.get(i);
        }
        return new String(raw, StandardCharsets.ISO_8859_1);
    }
}
