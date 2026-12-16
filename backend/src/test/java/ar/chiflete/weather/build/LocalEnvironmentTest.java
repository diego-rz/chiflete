package ar.chiflete.weather.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * El entorno local según {@code compose.yaml} (005, US5): lo único que se publica fuera de la red
 * interna es el frontend, en el 3000, y el backend se consulta en el 8081, el acceso de operación.
 *
 * <p>Lee los archivos tal como están en el repositorio, sin docker, sin red y sin resolver variables:
 * lo que se publica y lo que se consulta tiene que verse en el archivo, no depender del {@code .env}.
 *
 * <p>En US7 comprueba además los límites, los privilegios y la salud de cada servicio (005, FR-050 a
 * FR-052), también sin docker: que los contenedores queden {@code healthy} y sin errores de escritura se
 * comprueba con el paso 7 de {@code quickstart.md}.
 *
 * <p>Las pruebas se ejecutan desde {@code backend/}, como el resto de las que leen el contrato.
 */
class LocalEnvironmentTest {

    private static final Path COMPOSE = Path.of("..", "compose.yaml");
    private static final Path APPLICATION = Path.of("src", "main", "resources", "application.yaml");
    /** Tamaño de memoria como lo entiende Docker: bytes o con unidad (768m, 768MB, 1g, 512MiB). */
    private static final Pattern SIZE = Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:([kmgt])(?:i?b)?|b)?");

    /** Un puerto publicado: el del anfitrión y el del contenedor, tal como los declara el archivo. */
    private record Publication(String service, String published, String target) {
    }

    @Test
    @DisplayName("Del entorno local solo se publica el puerto 3000, el del frontend (005, FR-043)")
    void onlyThePort3000IsPublished() {
        List<Publication> publications = publications();

        assertThat(publications).as("puertos publicados por compose.yaml").isNotEmpty();
        assertThat(new TreeSet<>(publications.stream().map(Publication::published).toList()))
                .as("(005, FR-043) puertos del anfitrión que publica compose.yaml: %s", publications)
                .containsExactly("3000");
        assertThat(publications.stream().map(Publication::service).distinct().toList())
                .as("(005, FR-043) servicios que publican algún puerto").containsExactly("frontend");
    }

    @Test
    @DisplayName("El acceso de operación no se publica: ningún puerto lo expone y el backend no publica nada (005, FR-043)")
    void theOperationsPortIsNotPublished() {
        List<Publication> publications = publications();

        assertThat(publications.stream().map(Publication::target).toList())
                .as("(005, FR-043) puertos de contenedor publicados: %s", publications)
                .doesNotContain("8081", "8080");
        assertThat(publications.stream().filter(p -> p.service().equals("backend")).toList())
                .as("(005, FR-043) el backend queda en la red interna").isEmpty();
        services().forEach((name, service) -> assertThat(asMap(service).get("network_mode"))
                .as("(005, FR-043) el servicio %s no usa la red del anfitrión", name).isNotEqualTo("host"));
    }

    @Test
    @DisplayName("La salud del backend se consulta en el 8081, no en el puerto de la API (005, FR-040, FR-043)")
    void backendHealthIsCheckedOnTheOperationsPort() {
        Object healthcheck = asMap(services().get("backend")).get("healthcheck");
        assertThat(healthcheck).as("el backend declara un healthcheck").isNotNull();
        Object test = asMap(healthcheck).get("test");
        assertThat(test).as("el healthcheck declara qué ejecutar").isNotNull();
        String command = test instanceof List<?> list ? String.join(" ", list.stream().map(String::valueOf).toList())
                : String.valueOf(test);

        assertThat(command).as("(005, FR-040) la salud se consulta en el puerto de operación")
                .contains("/dev/tcp/127.0.0.1/8081").contains("/actuator/health").contains("status").contains("UP");
        assertThat(command).as("(005, FR-040) ya no se consulta en el puerto de la API").doesNotContain("8080");
    }

    @Test
    @DisplayName("El backend sirve la salud y las métricas, por omisión, en el 8081 y con MANAGEMENT_PORT (005, FR-040)")
    void operationsPortDefaultsTo8081() {
        Map<String, Object> application = load(APPLICATION);
        Object management = application.get("management");
        assertThat(management).as("application.yaml declara management").isNotNull();
        Object server = asMap(management).get("server");
        assertThat(server).as("application.yaml declara management.server (acceso distinto del de la API)")
                .isNotNull();

        assertThat(String.valueOf(asMap(server).get("port")))
                .as("(005, FR-040) management.server.port, que compose consulta en el 8081")
                .isEqualTo("${MANAGEMENT_PORT:8081}");
    }

    @Test
    @DisplayName("El frontend sigue llegando a la API del backend, no al acceso de operación (005, FR-040)")
    void frontendKeepsUsingTheApiPort() {
        Object environment = asMap(services().get("frontend")).get("environment");
        assertThat(environment).as("el frontend declara su entorno").isNotNull();

        assertThat(String.valueOf(asMap(environment).get("BACKEND_URL")))
                .as("(005, FR-040) la API sigue en el 8080 y el frontend no usa el acceso de operación")
                .isEqualTo("http://backend:8080");
    }

    // =====================================================================================
    // US7: límites, privilegios y salud de cada servicio (005, FR-050 a FR-052)
    //
    // Siguen la forma que fija research R15 (mem_limit, cpus, pids_limit, cap_drop, security_opt,
    // read_only y tmpfs), y aceptan además la equivalente de Compose bajo deploy.resources.limits. Los
    // valores tienen que verse literales en el archivo, no depender de variables ni del .env.
    // =====================================================================================

    @Test
    @DisplayName("Cada servicio limita la memoria con un valor mayor que cero (005, FR-050)")
    void everyServiceHasAMemoryLimit() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            Object limit = firstPresent(service.get("mem_limit"), limit(service, "memory"));
            if (limit == null) {
                return "no declara límite de memoria (mem_limit)";
            }
            long bytes = bytes(limit);
            return bytes > 0 ? null : "el límite de memoria '" + limit + "' no es un tamaño mayor que cero";
        });

        assertThat(problems).as("(005, FR-050) servicios sin límite de memoria válido").isEmpty();
    }

    @Test
    @DisplayName("Cada servicio limita el procesador con un valor mayor que cero (005, FR-050)")
    void everyServiceHasACpuLimit() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            Object limit = firstPresent(service.get("cpus"), limit(service, "cpus"));
            if (limit == null) {
                return "no declara límite de procesador (cpus)";
            }
            BigDecimal cpus = decimal(limit);
            return cpus != null && cpus.signum() > 0 ? null
                    : "el límite de procesador '" + limit + "' no es un número mayor que cero";
        });

        assertThat(problems).as("(005, FR-050) servicios sin límite de procesador válido").isEmpty();
    }

    @Test
    @DisplayName("Cada servicio limita el número de procesos con un entero positivo, no 0 ni -1 (005, FR-050)")
    void everyServiceHasAProcessLimit() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            Object limit = firstPresent(service.get("pids_limit"), limit(service, "pids"));
            if (limit == null) {
                return "no declara límite de procesos (pids_limit)";
            }
            BigDecimal pids = decimal(limit);
            // 0 y -1 significan "sin límite" para Docker.
            return pids != null && pids.signum() > 0 && pids.stripTrailingZeros().scale() <= 0 ? null
                    : "el límite de procesos '" + limit + "' no es un entero positivo (0 y -1 no limitan)";
        });

        assertThat(problems).as("(005, FR-050) servicios sin límite de procesos válido").isEmpty();
    }

    @Test
    @DisplayName("Ningún servicio añade capacidades: cap_drop es ALL, sin cap_add y sin privileged (005, FR-051)")
    void noServiceHasCapabilities() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            List<String> dropped = strings(service.get("cap_drop"));
            if (dropped.stream().noneMatch(c -> c.equalsIgnoreCase("ALL"))) {
                return "no quita todas las capacidades (cap_drop: [ALL]); declara " + dropped;
            }
            if (!strings(service.get("cap_add")).isEmpty()) {
                return "añade capacidades (cap_add: " + strings(service.get("cap_add")) + ")";
            }
            if (isTrue(service.get("privileged"))) {
                return "se ejecuta con privileged";
            }
            return null;
        });

        assertThat(problems).as("(005, FR-051) servicios con capacidades").isEmpty();
    }

    @Test
    @DisplayName("Ningún servicio puede ganar privilegios: security_opt incluye no-new-privileges activado (005, FR-051)")
    void noServiceCanGainPrivileges() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            List<String> options = strings(service.get("security_opt"));
            boolean enabled = options.stream().map(o -> o.trim().toLowerCase(Locale.ROOT))
                    .anyMatch(o -> o.equals("no-new-privileges") || o.equals("no-new-privileges:true")
                            || o.equals("no-new-privileges=true"));
            boolean disabled = options.stream().map(o -> o.trim().toLowerCase(Locale.ROOT))
                    .anyMatch(o -> o.equals("no-new-privileges:false") || o.equals("no-new-privileges=false"));
            return enabled && !disabled ? null
                    : "no activa no-new-privileges (security_opt: [no-new-privileges:true]); declara " + options;
        });

        assertThat(problems).as("(005, FR-051) servicios que pueden ganar privilegios").isEmpty();
    }

    @Test
    @DisplayName("Cada servicio tiene el sistema de archivos en solo lectura (005, FR-051)")
    void everyServiceHasAReadOnlyFilesystem() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) ->
                isTrue(service.get("read_only")) ? null : "no declara read_only: true");

        assertThat(problems).as("(005, FR-051) servicios con el sistema de archivos escribible").isEmpty();
    }

    @Test
    @DisplayName("Los temporales son tmpfs declarados, incluido /tmp, y no hay otros montajes escribibles (005, FR-051)")
    void temporariesAreDeclaredAndNothingElseIsWritable() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            List<String> temporaries = temporaries(service);
            // research R15: Tomcat en el backend y el servidor de Next.js en el frontend escriben en /tmp.
            if (!temporaries.contains("/tmp")) {
                return "no declara /tmp como temporal (tmpfs); declara " + temporaries;
            }
            if (temporaries.stream().anyMatch(path -> !path.startsWith("/") || path.equals("/"))) {
                return "declara un temporal que no es una ruta absoluta distinta de la raíz: " + temporaries;
            }
            List<String> writable = writableMounts(service);
            return writable.isEmpty() ? null
                    : "monta rutas escribibles que no son temporales, y anulan el solo lectura: " + writable;
        });

        assertThat(problems).as("(005, FR-051) servicios sin temporales declarados o con montajes escribibles")
                .isEmpty();
    }

    @Test
    @DisplayName("Los dos servicios comprueban su salud con una orden ejecutable, no desactivada (005, FR-052)")
    void everyServiceChecksItsHealth() {
        assertThat(services().keySet()).as("servicios de compose.yaml").contains("backend", "frontend");

        List<String> problems = perService((name, service) -> {
            Object healthcheck = service.get("healthcheck");
            if (healthcheck == null) {
                return "no declara healthcheck";
            }
            Map<String, Object> declared = asMap(healthcheck);
            if (isTrue(declared.get("disable"))) {
                return "desactiva el healthcheck";
            }
            Object test = declared.get("test");
            if (test == null) {
                return "el healthcheck no declara qué ejecutar (test)";
            }
            String command = healthcheckCommand(test);
            if (command.isBlank() || command.trim().equalsIgnoreCase("NONE")) {
                return "el healthcheck no ejecuta ninguna orden (test: " + test + ")";
            }
            return null;
        });

        assertThat(problems).as("(005, FR-052) servicios sin comprobación de salud").isEmpty();
    }

    @Test
    @DisplayName("La salud del frontend pide un camino de /api/ mal codificado y exige 404, que solo responde la guarda (005, FR-052)")
    void frontendHealthRequiresTheGuardToAnswer404() {
        Object healthcheck = asMap(services().get("frontend")).get("healthcheck");
        assertThat(healthcheck).as("(005, FR-052) el frontend declara un healthcheck").isNotNull();
        Object test = asMap(healthcheck).get("test");
        assertThat(test).as("(005, FR-052) el healthcheck del frontend declara qué ejecutar").isNotNull();
        String command = healthcheckCommand(test);

        assertThat(command).as("(005, FR-052) se consulta el puerto del frontend, en el propio contenedor")
                .containsPattern("(127\\.0\\.0\\.1|localhost|\\[::1\\]):3000");
        assertThat(command)
                .as("(005, FR-052) pide un camino de /api/ con una codificación de porcentaje no válida, como /api/%%ZZ")
                .containsPattern("/api/[^\\s'\"`)]*%(?![0-9A-Fa-f]{2})");
        assertThat(command).as("(005, FR-052) exige el estado 404").contains("404");
        assertThat(command).as("(005, FR-052) comprueba el frontend, no el backend ni su acceso de operación")
                .doesNotContain("8080").doesNotContain("8081").doesNotContain("backend");
    }

    /**
     * Ejecuta de verdad la orden de salud del frontend, con {@code node}, contra un servidor local que
     * responde el estado que se le indique, en un puerto libre (solo cambia el puerto del archivo).
     * Es lo que distingue una orden que exige el 404 de una que lo invierte o que sale siempre bien.
     */
    @Test
    @DisplayName("La orden de salud del frontend sale bien con un 404 y mal con cualquier otra respuesta o sin servidor (005, FR-052)")
    void frontendHealthCommandSucceedsOnlyWithA404() throws Exception {
        Assumptions.assumeTrue(nodeIsAvailable(), "node no está en el PATH: no se puede ejecutar la orden de salud");
        Object healthcheck = asMap(services().get("frontend")).get("healthcheck");
        assertThat(healthcheck).as("(005, FR-052) el frontend declara un healthcheck").isNotNull();
        List<String> command = healthcheckProcess(asMap(healthcheck).get("test"));

        try (LocalHttpServer server = new LocalHttpServer()) {
            List<String> local = onPort(command, server.port());
            server.status = 404;
            ProcessResult withNotFound = run(local);
            assertThat(withNotFound.exitCode()).as("(005, FR-052) con un 404 la salud sale bien: %s", withNotFound.output())
                    .isZero();
            assertThat(server.targets()).as("(005, FR-052) la orden llegó al servidor con el camino mal codificado")
                    .isNotEmpty().allMatch(target -> Pattern.compile("^/api/[^\\s?#]*%(?![0-9A-Fa-f]{2})").matcher(target).find());

            for (int status : new int[] {200, 204, 301, 400, 500, 503}) {
                server.status = status;
                ProcessResult other = run(local);
                assertThat(other.exitCode()).as("(005, FR-052) con un %s la salud sale mal: %s", status, other.output())
                        .isNotZero();
            }

            server.status = 404;
            assertThat(run(local).exitCode()).as("(005, FR-052) vuelve a salir bien con otro 404").isZero();
        }
        // Sin servidor que responda: la orden también debe fallar, no dar la salud por buena.
        ProcessResult withoutServer = run(onPort(command, LocalHttpServer.freePort()));
        assertThat(withoutServer.exitCode()).as("(005, FR-052) sin servidor la salud sale mal: %s", withoutServer.output())
                .isNotZero();
    }

    // =====================================================================================
    // Apoyo
    // =====================================================================================

    private record ProcessResult(int exitCode, String output) {
    }

    private static boolean nodeIsAvailable() {
        try {
            return run(List.of("node", "--version")).exitCode() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** La orden como la ejecuta compose: la forma {@code CMD} tal cual y {@code CMD-SHELL} o el texto con un shell. */
    private static List<String> healthcheckProcess(Object test) {
        if (test instanceof List<?> list && !list.isEmpty()) {
            List<String> parts = list.stream().map(String::valueOf).toList();
            if (parts.get(0).equals("CMD")) {
                return parts.subList(1, parts.size());
            }
            if (parts.get(0).equals("CMD-SHELL")) {
                return List.of("sh", "-c", String.join(" ", parts.subList(1, parts.size())));
            }
            return parts;
        }
        return List.of("sh", "-c", String.valueOf(test));
    }

    /** La misma orden con el puerto 3000 del frontend cambiado por el de la prueba. */
    private static List<String> onPort(List<String> command, int port) {
        Pattern frontend = Pattern.compile("(127\\.0\\.0\\.1|localhost|\\[::1\\]):3000");
        List<String> replaced = command.stream().map(part -> frontend.matcher(part).replaceAll("$1:" + port)).toList();
        assertThat(replaced).as("(005, FR-052) la orden consulta el puerto 3000 del frontend").isNotEqualTo(command);
        return replaced;
    }

    private static ProcessResult run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new ProcessResult(-1, "la orden no terminó en 30 s");
            }
            return new ProcessResult(process.exitValue(), new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            process.destroyForcibly();
        }
    }

    /**
     * Servidor HTTP mínimo sobre un {@code ServerSocket} en un puerto libre del bucle local. No usa
     * {@code HttpServer} porque este rechaza con un 400 el camino mal codificado que la prueba necesita recibir.
     */
    private static final class LocalHttpServer implements AutoCloseable {
        volatile int status = 404;
        private final ServerSocket socket;
        private final List<String> targets = new CopyOnWriteArrayList<>();
        private final Thread acceptor;

        LocalHttpServer() throws IOException {
            socket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
            acceptor = new Thread(this::serve, "salud-de-prueba");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        static int freePort() throws IOException {
            try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                return probe.getLocalPort();
            }
        }

        int port() {
            return socket.getLocalPort();
        }

        List<String> targets() {
            return targets;
        }

        private void serve() {
            while (!socket.isClosed()) {
                try (Socket client = socket.accept()) {
                    client.setSoTimeout(5000);
                    BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1));
                    String requestLine = in.readLine();
                    for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                        // Se descartan las cabeceras.
                    }
                    if (requestLine != null) {
                        targets.add(requestLine.split(" ")[1]);
                    }
                    client.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.ISO_8859_1));
                    client.getOutputStream().flush();
                } catch (IOException closedOrCut) {
                    // El cierre del servidor o un cliente que se fue.
                }
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
            try {
                acceptor.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Aplica una comprobación a cada servicio; devuelve "servicio: problema" por cada una que falla. */
    private static List<String> perService(BiFunction<String, Map<String, Object>, String> check) {
        List<String> problems = new ArrayList<>();
        services().forEach((name, service) -> {
            String problem = check.apply(name, asMap(service));
            if (problem != null) {
                problems.add(name + ": " + problem);
            }
        });
        return problems;
    }

    /** Un límite de {@code deploy.resources.limits}, la forma equivalente de Compose, o null. */
    private static Object limit(Map<String, Object> service, String key) {
        Object deploy = service.get("deploy");
        if (!(deploy instanceof Map<?, ?> deployMap)) {
            return null;
        }
        Object resources = deployMap.get("resources");
        if (!(resources instanceof Map<?, ?> resourcesMap)) {
            return null;
        }
        Object limits = resourcesMap.get("limits");
        return limits instanceof Map<?, ?> limitsMap ? limitsMap.get(key) : null;
    }

    private static Object firstPresent(Object first, Object second) {
        return first != null ? first : second;
    }

    private static boolean isTrue(Object value) {
        return value != null && String.valueOf(value).trim().equalsIgnoreCase("true");
    }

    private static List<String> strings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of(String.valueOf(value));
    }

    /** Un tamaño en bytes ({@code 768m}, {@code 1g}, {@code 805306368}); 0 si no se entiende. */
    private static long bytes(Object value) {
        Matcher matcher = SIZE.matcher(String.valueOf(value).trim());
        if (!matcher.matches()) {
            return 0;
        }
        BigDecimal amount = new BigDecimal(matcher.group(1));
        String unit = matcher.group(2) == null ? "" : matcher.group(2).toLowerCase(Locale.ROOT);
        long factor = switch (unit) {
            case "k" -> 1L << 10;
            case "m" -> 1L << 20;
            case "g" -> 1L << 30;
            case "t" -> 1L << 40;
            default -> 1L;
        };
        return amount.multiply(BigDecimal.valueOf(factor)).longValue();
    }

    private static BigDecimal decimal(Object value) {
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Los temporales: {@code tmpfs} (texto o lista, con opciones tras ':') y los montajes de tipo tmpfs. */
    private static List<String> temporaries(Map<String, Object> service) {
        List<String> paths = new ArrayList<>();
        for (String entry : strings(service.get("tmpfs"))) {
            int colon = entry.indexOf(':');
            paths.add((colon < 0 ? entry : entry.substring(0, colon)).trim());
        }
        for (Object volume : volumes(service)) {
            if (volume instanceof Map<?, ?> longSyntax && "tmpfs".equals(String.valueOf(longSyntax.get("type")))) {
                paths.add(String.valueOf(longSyntax.get("target")));
            }
        }
        return paths;
    }

    /** Montajes de {@code volumes} que no son tmpfs ni de solo lectura. */
    private static List<String> writableMounts(Map<String, Object> service) {
        List<String> writable = new ArrayList<>();
        for (Object volume : volumes(service)) {
            if (volume instanceof Map<?, ?> longSyntax) {
                boolean tmpfs = "tmpfs".equals(String.valueOf(longSyntax.get("type")));
                if (!tmpfs && !isTrue(longSyntax.get("read_only"))) {
                    writable.add(String.valueOf(longSyntax.get("target")));
                }
            } else {
                // Sintaxis corta: origen:destino[:opciones]; solo lectura si las opciones incluyen "ro".
                String[] parts = String.valueOf(volume).split(":");
                boolean readOnly = parts.length >= 3 && List.of(parts[2].split(",")).contains("ro");
                if (!readOnly) {
                    writable.add(String.valueOf(volume));
                }
            }
        }
        return writable;
    }

    private static List<?> volumes(Map<String, Object> service) {
        Object volumes = service.get("volumes");
        return volumes instanceof List<?> list ? list : List.of();
    }

    /** La orden de un healthcheck, en forma de lista (CMD, CMD-SHELL) o de texto, como una sola línea. */
    private static String healthcheckCommand(Object test) {
        return test instanceof List<?> list ? String.join(" ", list.stream().map(String::valueOf).toList())
                : String.valueOf(test);
    }

    private static Map<String, Object> load(Path file) {
        assertThat(file).as("archivo que lee la prueba").exists();
        try (Reader reader = Files.newBufferedReader(file)) {
            Object document = new Yaml().load(reader);
            return asMap(document);
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + file, e);
        }
    }

    private static Map<String, Object> services() {
        Object services = load(COMPOSE).get("services");
        assertThat(services).as("compose.yaml declara servicios").isNotNull();
        return asMap(services);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).as("se esperaba un objeto YAML").isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    /** Todos los puertos que publican los servicios, en sintaxis corta ({@code 3000:3000}) o larga. */
    private static List<Publication> publications() {
        List<Publication> publications = new ArrayList<>();
        services().forEach((name, service) -> {
            Object ports = asMap(service).get("ports");
            if (ports == null) {
                return;
            }
            assertThat(ports).as("ports del servicio %s", name).isInstanceOf(List.class);
            for (Object port : (List<?>) ports) {
                publications.add(publication(name, port));
            }
        });
        return publications;
    }

    private static Publication publication(String service, Object port) {
        if (port instanceof Map<?, ?> longSyntax) {
            Object published = longSyntax.get("published");
            return new Publication(service, published == null ? "" : String.valueOf(published),
                    String.valueOf(longSyntax.get("target")));
        }
        // Sintaxis corta: [ip:]publicado:contenedor[/protocolo]; con un solo número, el anfitrión elige el suyo.
        String text = String.valueOf(port);
        String withoutProtocol = text.contains("/") ? text.substring(0, text.indexOf('/')) : text;
        String[] parts = withoutProtocol.split(":");
        return switch (parts.length) {
            case 1 -> new Publication(service, "", parts[0]);
            case 2 -> new Publication(service, parts[0], parts[1]);
            default -> new Publication(service, parts[parts.length - 2], parts[parts.length - 1]);
        };
    }
}
