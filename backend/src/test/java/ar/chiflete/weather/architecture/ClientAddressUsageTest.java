package ar.chiflete.weather.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * La aplicación no lee, guarda ni usa la dirección IP del cliente (005, FR-076). Se comprueba en el
 * código fuente de los dos componentes: ni la dirección que ve el servidor, ni las cabeceras con las
 * que un intermediario la reenvía. El límite de frecuencia por cliente es del borde del despliegue
 * (FR-077), no de la aplicación.
 *
 * <p>Las pruebas se ejecutan desde {@code backend/}. Como {@code HexagonalArchitectureTest}, lee el
 * código y no necesita dependencias adicionales.
 */
class ClientAddressUsageTest {

    private static final Path BACKEND_MAIN = Path.of("src/main");
    private static final Path FRONTEND_SRC = Path.of("../frontend/src");

    private static final Set<String> SOURCE_EXTENSIONS = Set.of(".java", ".yaml", ".yml", ".properties", ".ts", ".tsx",
            ".mts", ".js", ".mjs");

    /** Formas de leer o usar la dirección del cliente en Java, Spring, Next.js y Node. */
    private static final List<Pattern> FORBIDDEN = List.of(
            // Cabeceras con las que un intermediario reenvía la dirección del cliente.
            Pattern.compile("x-forwarded-(for|host|proto|port)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("x-real-ip|x-client-ip|x-cluster-client-ip|cf-connecting-ip|true-client-ip|fastly-client-ip",
                    Pattern.CASE_INSENSITIVE),
            Pattern.compile("[\"'`]forwarded[\"'`]", Pattern.CASE_INSENSITIVE),
            // Dirección del cliente en la API de servlets y en Spring.
            Pattern.compile("getRemote(Addr|Host|Port)\\b"),
            Pattern.compile("\\bremote(Addr|Address|Host|Ip)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("ForwardedHeaderFilter|RemoteIpFilter|RemoteIpValve"),
            Pattern.compile("forward[-_]headers[-_]strategy", Pattern.CASE_INSENSITIVE),
            Pattern.compile("remote[-_]ip", Pattern.CASE_INSENSITIVE),
            // Dirección del cliente en Next.js y Node.
            Pattern.compile("\\b(req|request)\\.ip\\b"),
            Pattern.compile("socket\\.remote"));

    @Test
    @DisplayName("El backend no usa la dirección del cliente ni las cabeceras que la reenvían (005, FR-076)")
    void backendDoesNotUseTheClientAddress() throws IOException {
        List<Path> files = sourcesUnder(BACKEND_MAIN);

        assertThat(files).as("(005, FR-076) archivos del backend revisados").hasSizeGreaterThan(20);
        assertThat(violationsIn(files)).as("(005, FR-076) usos de la dirección del cliente en el backend").isEmpty();
    }

    @Test
    @DisplayName("El frontend no usa la dirección del cliente ni las cabeceras que la reenvían (005, FR-076)")
    void frontendDoesNotUseTheClientAddress() throws IOException {
        List<Path> files = sourcesUnder(FRONTEND_SRC);

        assertThat(files).as("(005, FR-076) archivos del frontend revisados").hasSizeGreaterThan(20);
        assertThat(violationsIn(files)).as("(005, FR-076) usos de la dirección del cliente en el frontend").isEmpty();
    }

    @Test
    @DisplayName("El detector reconoce los usos prohibidos y no marca el código ajeno (005, FR-076)")
    void detectorFlagsForbiddenUsesOnly() {
        assertThat(isForbidden("String ip = request.getRemoteAddr();")).isTrue();
        assertThat(isForbidden("String host = request.getRemoteHost();")).isTrue();
        assertThat(isForbidden("request.getHeader(\"X-Forwarded-For\")")).isTrue();
        assertThat(isForbidden("const ip = request.headers.get(\"x-forwarded-for\");")).isTrue();
        assertThat(isForbidden("const ip = req.headers.get('x-real-ip')")).isTrue();
        assertThat(isForbidden("headers.get(\"forwarded\")")).isTrue();
        assertThat(isForbidden("const address = request.ip;")).isTrue();
        assertThat(isForbidden("const a = req.socket.remoteAddress;")).isTrue();
        assertThat(isForbidden("server.forward-headers-strategy: framework")).isTrue();
        assertThat(isForbidden("return new ForwardedHeaderFilter();")).isTrue();

        assertThat(isForbidden("const userId = request.headers.get(\"accept-language\");")).isFalse();
        assertThat(isForbidden("response.headers.set(\"Cache-Control\", \"no-store\");")).isFalse();
        assertThat(isForbidden("// no se lee ninguna dirección")).isFalse();
        assertThat(isForbidden("const forwardedQuery = await forward(request);")).isFalse();
    }

    private static List<Path> sourcesUnder(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> SOURCE_EXTENSIONS.stream().anyMatch(path.toString()::endsWith))
                    .toList();
        }
    }

    private static List<String> violationsIn(List<Path> files) throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                if (isForbidden(lines.get(i))) {
                    violations.add(file + ":" + (i + 1) + ": " + lines.get(i).strip());
                }
            }
        }
        return violations;
    }

    /** Las líneas de comentario no cuentan: pueden explicar que la dirección no se usa. */
    private static boolean isForbidden(String line) {
        String code = line.strip();
        if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*") || code.startsWith("#")) {
            return false;
        }
        return FORBIDDEN.stream().anyMatch(pattern -> pattern.matcher(code).find());
    }
}
