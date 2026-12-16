package ar.chiflete.weather.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;

/**
 * La construcción es reproducible y se mantiene al día (005, US6), según los archivos del repositorio:
 * los Dockerfile, {@code .github/dependabot.yml}, el wrapper de Maven y {@code SECURITY.md}.
 *
 * <p>Lee los archivos tal como están, sin docker, sin red y sin construir nada (research R16). Lo que
 * exige construir las imágenes o descargar la distribución de Maven se comprueba con el paso 6 de
 * {@code quickstart.md}.
 *
 * <p>No fija versiones ni índices concretos: comprueba que cada imagen lleve etiqueta e índice, no cuáles.
 *
 * <p>Las pruebas se ejecutan desde {@code backend/}, como el resto de las que leen archivos del repositorio.
 */
class BuildFilesTest {

    private static final Path ROOT = Path.of("..");
    private static final Path BACKEND_DOCKERFILE = ROOT.resolve("backend").resolve("Dockerfile");
    private static final Path FRONTEND_DOCKERFILE = ROOT.resolve("frontend").resolve("Dockerfile");
    private static final Path DEPENDABOT = ROOT.resolve(".github").resolve("dependabot.yml");
    private static final Path WRAPPER_PROPERTIES = ROOT.resolve("backend").resolve(".mvn").resolve("wrapper")
            .resolve("maven-wrapper.properties");
    private static final Path SECURITY_POLICY = ROOT.resolve("SECURITY.md");

    /** {@code nombre:etiqueta@sha256:<64 hexadecimales>}: etiqueta legible junto al identificador del contenido. */
    private static final Pattern PINNED_IMAGE = Pattern
            .compile("^[^@\\s]+:[^:@/\\s]+@sha256:[0-9a-f]{64}$");

    // =====================================================================================
    // FR-044: imágenes base fijadas por contenido
    // =====================================================================================

    @ParameterizedTest(name = "Toda imagen externa de {0}/Dockerfile lleva etiqueta y @sha256 (005, FR-044)")
    @ValueSource(strings = {"backend", "frontend"})
    void everyExternalImageIsPinnedByContent(String component) {
        Path dockerfile = ROOT.resolve(component).resolve("Dockerfile");
        List<Stage> stages = stages(dockerfile);
        List<String> images = new ArrayList<>();
        List<String> problems = new ArrayList<>();

        for (Stage stage : stages) {
            if (stage.isExternal()) {
                images.add(stage.reference());
                if (!PINNED_IMAGE.matcher(stage.reference()).matches()) {
                    problems.add("línea %d: FROM %s".formatted(stage.line(), stage.reference()));
                }
            }
            // COPY --from=<imagen> también descarga una imagen: si no es una etapa ni un número, es externa.
            for (Instruction instruction : stage.body()) {
                String source = copyOrigin(instruction);
                if (source != null && !source.matches("\\d+") && stage.earlier(source, stages) == null) {
                    images.add(source);
                    if (!PINNED_IMAGE.matcher(source).matches()) {
                        problems.add("línea %d: %s --from=%s".formatted(instruction.line(), instruction.keyword(),
                                source));
                    }
                }
            }
        }

        assertThat(images).as("(005, FR-044) imágenes externas que usa %s", dockerfile).isNotEmpty();
        assertThat(problems)
                .as("(005, FR-044) imágenes de %s sin la forma etiqueta@sha256:<64 hexadecimales> "
                        + "(o que no se pueden resolver a una imagen concreta)", dockerfile)
                .isEmpty();
    }

    // =====================================================================================
    // FR-045 y FR-048: propuestas automáticas de actualización
    // =====================================================================================

    @Test
    @DisplayName("dependabot.yml actualiza las imágenes base de las carpetas backend y frontend (005, FR-045)")
    void dependabotProposesBaseImageUpdatesForBothFolders() {
        assertThat(BACKEND_DOCKERFILE).as("(005, FR-045) Dockerfile del backend").exists();
        assertThat(FRONTEND_DOCKERFILE).as("(005, FR-045) Dockerfile del frontend").exists();

        Set<String> folders = new HashSet<>();
        for (Map<String, Object> entry : dependabotEntries("docker")) {
            Object directory = entry.get("directory");
            if (directory != null) {
                folders.add(folder(directory));
            }
            Object directories = entry.get("directories");
            if (directories instanceof List<?> list) {
                list.forEach(item -> folders.add(folder(item)));
            }
        }

        assertThat(folders)
                .as("(005, FR-045) carpetas con package-ecosystem docker en dependabot.yml")
                .contains("/backend", "/frontend");
    }

    @ParameterizedTest(name = "dependabot.yml espera 7 días en {0} (005, FR-048)")
    @ValueSource(strings = {"maven", "npm", "docker", "github-actions"})
    void dependabotWaitsSevenDaysInEveryEcosystem(String ecosystem) {
        List<Map<String, Object>> entries = dependabotEntries(ecosystem);

        assertThat(entries).as("(005, FR-048) dependabot.yml declara el ecosistema %s", ecosystem).isNotEmpty();
        for (Map<String, Object> entry : entries) {
            Object cooldown = entry.get("cooldown");
            assertThat(cooldown)
                    .as("(005, FR-048) %s (%s) declara cooldown", ecosystem, directoriesOf(entry)).isNotNull()
                    .isInstanceOf(Map.class);
            assertThat(String.valueOf(asMap(cooldown).get("default-days")))
                    .as("(005, FR-048) cooldown.default-days de %s (%s)", ecosystem, directoriesOf(entry))
                    .isEqualTo("7");
        }
    }

    // =====================================================================================
    // FR-046: las imágenes finales no llevan gestores de paquetes ni herramientas de construcción
    // =====================================================================================

    @ParameterizedTest(name = "La etapa final del frontend borra {0} como root (005, FR-046)")
    @ValueSource(strings = {"npm", "npx", "corepack", "yarn"})
    void frontendFinalStageDeletesPackageManagers(String tool) {
        List<Stage> stages = stages(FRONTEND_DOCKERFILE);
        assertThat(stages).as("(005, FR-046) etapas del Dockerfile del frontend").isNotEmpty();
        Stage last = stages.getLast();
        Pattern named = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(tool) + "(?![A-Za-z0-9_])");

        boolean deleted = false;
        boolean deletedAsNonRoot = false;
        String user = null; // sin USER, la etapa hereda root de la imagen de Node
        for (Instruction instruction : last.body()) {
            if (instruction.keyword().equals("USER")) {
                user = instruction.args().split("[\\s:]+")[0];
            } else if (instruction.keyword().equals("RUN")) {
                boolean root = user == null || user.equals("root") || user.equals("0");
                for (List<String> command : commands(instruction)) {
                    boolean removes = !command.isEmpty()
                            && (command.getFirst().equals("rm") || command.getFirst().equals("unlink"));
                    if (removes && command.stream().skip(1).anyMatch(token -> !token.contains("{") && named.matcher(token).find())) {
                        deleted |= root;
                        deletedAsNonRoot |= !root;
                    }
                }
            }
        }

        assertThat(deleted)
                .as("(005, FR-046) la etapa final del frontend (línea %d) tiene un RUN con rm o unlink de %s "
                        + "(sin llaves {a,b}: el sh de Alpine no las expande)%s",
                        last.line(), tool,
                        deletedAsNonRoot ? ", pero después de USER, cuando ya no es root y el borrado falla" : "")
                .isTrue();
    }

    @Test
    @DisplayName("La etapa final del backend parte de una imagen JRE, no de un JDK (005, FR-046)")
    void backendFinalStageStartsFromAJre() {
        List<Stage> stages = stages(BACKEND_DOCKERFILE);
        assertThat(stages).as("(005, FR-046) etapas del Dockerfile del backend").isNotEmpty();

        Stage last = stages.getLast();
        String reference = last.reference();
        // Si la etapa final parte de otra etapa, se sigue la cadena hasta la imagen externa.
        for (int guard = 0; guard < stages.size(); guard++) {
            Stage parent = last.earlier(reference, stages);
            if (parent == null) {
                break;
            }
            reference = parent.reference();
        }
        List<String> parts = Arrays.asList(reference.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"));

        assertThat(parts).as("(005, FR-046) la imagen de la que parte la etapa final del backend: %s", reference)
                .contains("jre").doesNotContain("jdk");
    }

    // =====================================================================================
    // FR-047: distribución de Maven verificada con una suma de comprobación versionada
    // =====================================================================================

    @Test
    @DisplayName("maven-wrapper.properties versiona distributionSha256Sum, de 64 dígitos hexadecimales (005, FR-047)")
    void mavenDistributionHasAChecksum() {
        assertThat(WRAPPER_PROPERTIES).as("(005, FR-047) propiedades del wrapper de Maven").exists();
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(WRAPPER_PROPERTIES)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + WRAPPER_PROPERTIES, e);
        }

        assertThat(properties.getProperty("distributionSha256Sum"))
                .as("(005, FR-047) distributionSha256Sum en %s", WRAPPER_PROPERTIES).isNotNull()
                .matches("[0-9a-fA-F]{64}");
    }

    // =====================================================================================
    // FR-049: los enlaces de la política de seguridad llevan a un destino existente
    // =====================================================================================

    @Test
    @DisplayName("Los enlaces relativos de SECURITY.md llevan a un archivo, carpeta o título que existe (005, FR-049)")
    void securityPolicyLinksPointToExistingTargets() {
        assertThat(SECURITY_POLICY).as("(005, FR-049) política de seguridad").exists();
        String markdown = read(SECURITY_POLICY);
        List<String> problems = new ArrayList<>();

        for (String target : linkTargets(markdown)) {
            if (target.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*") || target.startsWith("//")) {
                continue; // enlaces externos: no se comprueban sin red
            }
            int hash = target.indexOf('#');
            String fragment = hash < 0 ? "" : target.substring(hash + 1);
            String withoutFragment = hash < 0 ? target : target.substring(0, hash);
            int query = withoutFragment.indexOf('?');
            String rawPath = query < 0 ? withoutFragment : withoutFragment.substring(0, query);
            String path = URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8);

            Path resolved;
            if (path.isEmpty()) {
                resolved = SECURITY_POLICY;
            } else if (path.startsWith("/")) {
                resolved = ROOT.resolve(path.substring(1)).normalize();
            } else {
                resolved = SECURITY_POLICY.resolveSibling(path).normalize();
            }
            if (!Files.exists(resolved) || !resolved.toAbsolutePath().normalize()
                    .startsWith(ROOT.toAbsolutePath().normalize())) {
                problems.add("%s: no existe %s".formatted(target, resolved));
                continue;
            }
            if (!fragment.isEmpty() && Files.isRegularFile(resolved) && resolved.toString().endsWith(".md")
                    && !headingAnchors(read(resolved)).contains(fragment.toLowerCase(Locale.ROOT))) {
                problems.add("%s: %s no tiene ningún título con ese ancla".formatted(target, resolved));
            }
        }

        assertThat(problems).as("(005, FR-049) enlaces rotos en %s", SECURITY_POLICY).isEmpty();
    }

    // =====================================================================================
    // Apoyo: Dockerfile
    // =====================================================================================

    /** Una instrucción con sus líneas de continuación unidas y sin comentarios. */
    private record Instruction(String keyword, String args, int line) {
    }

    /**
     * Una etapa: su {@code FROM} (con las variables ARG globales ya sustituidas), si descarga una imagen
     * externa (ni parte de otra etapa ni es {@code scratch}) y las instrucciones siguientes.
     */
    private record Stage(String alias, String reference, boolean isExternal, int line, List<Instruction> body) {

        /** La etapa anterior a esta que se llama {@code name}, o {@code null} si no la hay. */
        Stage earlier(String name, List<Stage> stages) {
            for (Stage stage : stages) {
                if (stage == this) {
                    return null;
                }
                if (stage.alias() != null && stage.alias().equalsIgnoreCase(name)) {
                    return stage;
                }
            }
            return null;
        }
    }

    private static List<Stage> stages(Path dockerfile) {
        assertThat(dockerfile).as("Dockerfile que lee la prueba").exists();
        Map<String, String> globals = new HashMap<>();
        List<Stage> stages = new ArrayList<>();
        List<Instruction> body = null;
        for (Instruction instruction : instructions(dockerfile)) {
            switch (instruction.keyword()) {
                case "FROM" -> {
                    List<String> tokens = Arrays.stream(instruction.args().split("\\s+"))
                            .filter(token -> !token.startsWith("--")).toList();
                    assertThat(tokens).as("FROM sin imagen en la línea %d", instruction.line()).isNotEmpty();
                    String alias = tokens.size() >= 3 && tokens.get(1).equalsIgnoreCase("AS") ? tokens.get(2) : null;
                    String reference = substitute(tokens.getFirst(), globals);
                    boolean external = !reference.equalsIgnoreCase("scratch") && stages.stream()
                            .noneMatch(stage -> stage.alias() != null && stage.alias().equalsIgnoreCase(reference));
                    body = new ArrayList<>();
                    stages.add(new Stage(alias, reference, external, instruction.line(), body));
                }
                case "ARG" -> {
                    if (body == null) {
                        String[] pair = instruction.args().split("=", 2);
                        if (pair.length == 2) {
                            globals.put(pair[0].strip(), pair[1].strip().replaceAll("^[\"']|[\"']$", ""));
                        }
                    } else {
                        body.add(instruction);
                    }
                }
                default -> {
                    if (body != null) {
                        body.add(instruction);
                    }
                }
            }
        }
        return stages;
    }

    private static List<Instruction> instructions(Path dockerfile) {
        List<String> lines;
        try {
            lines = Files.readAllLines(dockerfile);
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + dockerfile, e);
        }
        List<Instruction> result = new ArrayList<>();
        StringBuilder current = null;
        int start = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.startsWith("#") || (line.isEmpty())) {
                continue; // comentarios y líneas vacías, también dentro de una continuación
            }
            if (current == null) {
                current = new StringBuilder();
                start = i + 1;
            }
            boolean continues = line.endsWith("\\");
            current.append(continues ? line.substring(0, line.length() - 1) : line).append(' ');
            if (!continues) {
                String text = current.toString().strip();
                String[] parts = text.split("\\s+", 2);
                result.add(new Instruction(parts[0].toUpperCase(Locale.ROOT), parts.length > 1 ? parts[1] : "",
                        start));
                current = null;
            }
        }
        return result;
    }

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{(\\w+)(?::-([^}]*))?\\}|\\$(\\w+)");

    /** Sustituye los ARG globales; lo que no se puede resolver queda con su {@code $}, que no pasa FR-044. */
    private static String substitute(String reference, Map<String, String> globals) {
        Matcher matcher = VARIABLE.matcher(reference);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
            String value = globals.getOrDefault(name, matcher.group(2));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value != null ? value : matcher.group()));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** El origen de {@code COPY --from=...}, o {@code null} si la instrucción no lo declara. */
    private static String copyOrigin(Instruction instruction) {
        if (!instruction.keyword().equals("COPY") && !instruction.keyword().equals("ADD")) {
            return null;
        }
        for (String token : instruction.args().split("\\s+")) {
            if (token.startsWith("--from=")) {
                return token.substring("--from=".length());
            }
        }
        return null;
    }

    /** Los comandos de un RUN, separados por {@code &&}, {@code ||}, {@code ;} y {@code |}, en palabras. */
    private static List<List<String>> commands(Instruction run) {
        String args = run.args().strip();
        if (args.startsWith("[")) {
            args = args.replaceAll("[\\[\\]\",]", " "); // forma exec: RUN ["rm", "-rf", "..."]
        }
        List<List<String>> commands = new ArrayList<>();
        for (String part : args.split("\\s*(?:&&|\\|\\||;|\\|)\\s*")) {
            List<String> words = new ArrayList<>(Arrays.asList(part.strip().split("\\s+")));
            if (!words.isEmpty() && words.getFirst().equals("sudo")) {
                words.removeFirst();
            }
            commands.add(words);
        }
        return commands;
    }

    // =====================================================================================
    // Apoyo: YAML
    // =====================================================================================

    private static List<Map<String, Object>> dependabotEntries(String ecosystem) {
        assertThat(DEPENDABOT).as("configuración de Dependabot").exists();
        Object updates = load(DEPENDABOT).get("updates");
        assertThat(updates).as("dependabot.yml declara updates").isInstanceOf(List.class);
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Object update : (List<?>) updates) {
            Map<String, Object> entry = asMap(update);
            if (ecosystem.equals(entry.get("package-ecosystem"))) {
                entries.add(entry);
            }
        }
        return entries;
    }

    private static String folder(Object directory) {
        String text = String.valueOf(directory);
        return text.length() > 1 && text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
    }

    private static String directoriesOf(Map<String, Object> entry) {
        Object directories = entry.get("directories");
        return String.valueOf(directories != null ? directories : entry.get("directory"));
    }

    private static Map<String, Object> load(Path file) {
        assertThat(file).as("archivo que lee la prueba").exists();
        try (Reader reader = Files.newBufferedReader(file)) {
            return asMap(new Yaml().load(reader));
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + file, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).as("se esperaba un objeto YAML").isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    // =====================================================================================
    // Apoyo: Markdown
    // =====================================================================================

    private static final Pattern FENCE = Pattern.compile("(?ms)^ {0,3}(```|~~~).*?^ {0,3}\\1[^\\n]*$");
    private static final Pattern INLINE_CODE = Pattern.compile("`+[^`]*`+");
    private static final Pattern INLINE_LINK = Pattern
            .compile("!?\\[[^\\]]*\\]\\(\\s*(<[^>]*>|[^)\\s]+)(?:\\s+(?:\"[^\"]*\"|'[^']*'))?\\s*\\)");
    private static final Pattern REFERENCE_LINK = Pattern.compile("(?m)^ {0,3}\\[[^\\]]+\\]:\\s*(<[^>]*>|\\S+)");
    private static final Pattern HTML_LINK = Pattern.compile("(?i)\\bhref\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern HEADING = Pattern.compile("(?m)^ {0,3}#{1,6}\\s+(.*?)\\s*#*\\s*$");

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new AssertionError("No se pudo leer " + file, e);
        }
    }

    private static String withoutCode(String markdown) {
        return INLINE_CODE.matcher(FENCE.matcher(markdown).replaceAll("")).replaceAll("");
    }

    /** Destinos de los enlaces en línea, de referencia y HTML, fuera del código. */
    private static List<String> linkTargets(String markdown) {
        String text = withoutCode(markdown);
        List<String> targets = new ArrayList<>();
        for (Pattern pattern : List.of(INLINE_LINK, REFERENCE_LINK, HTML_LINK)) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                String target = matcher.group(1).strip();
                targets.add(target.startsWith("<") && target.endsWith(">")
                        ? target.substring(1, target.length() - 1) : target);
            }
        }
        return targets;
    }

    /** Anclas de los títulos como las genera GitHub: minúsculas, sin signos, espacios a guiones, repetidos con -1. */
    private static Set<String> headingAnchors(String markdown) {
        Set<String> anchors = new HashSet<>();
        Map<String, Integer> seen = new HashMap<>();
        Matcher matcher = HEADING.matcher(FENCE.matcher(markdown).replaceAll(""));
        while (matcher.find()) {
            String title = matcher.group(1).replaceAll("!?\\[([^\\]]*)\\]\\([^)]*\\)", "$1").replace("`", "")
                    .replace("*", "");
            String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}_\\- ]", "")
                    .replace(' ', '-');
            int count = seen.merge(slug, 1, Integer::sum) - 1;
            anchors.add(count == 0 ? slug : slug + "-" + count);
        }
        return anchors;
    }
}
