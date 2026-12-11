import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Java port of tools/check_i18n.py.
 *
 * <p>Run from the repository root with only a JDK installed:
 *
 * <pre>
 *   java tools/CheckI18n.java --strict
 *   java tools/CheckI18n.java --status
 *   java tools/CheckI18n.java --write-status docs/i18n/STATUS.md
 * </pre>
 *
 * <p>Compile the checker and its tests together to run the parity tests:
 *
 * <pre>
 *   javac -d tools/build tools/CheckI18n.java tools/TestCheckI18n.java
 *   java -cp tools/build TestCheckI18n
 * </pre>
 */
public final class CheckI18n {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final Pattern PLACEHOLDER_RE = Pattern.compile("%(?:(\\d+)\\$)?([-+0#,(]*)(\\d+)?(?:\\.(\\d+))?([tT][A-Za-z]|[A-Za-z])");
    private static final Pattern TAG_RE = Pattern.compile("<([A-Za-z][A-Za-z0-9_.-]*)(?:\\s[^<>]*)?>|</([A-Za-z][A-Za-z0-9_.-]*)\\s*>");
    private static final Pattern CJK_RE = Pattern.compile("[\\u3400-\\u4dbf\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7af]");
    private static final Pattern BCP47_RE = Pattern.compile("^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8})*$");
    private static final Pattern NUMBER_RE = Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    private static final Set<String> VALID_QUALITIES = Set.of("human", "machine");
    private static final Set<String> VALID_QUANTITIES = Set.of("zero", "one", "two", "few", "many", "other");
    private static final List<String> LEGACY_BRANDS = List.of("KigHelper", "Kighelper", "kighelper");

    private static final Path ROOT = findRoot();
    private static final Path RES_DIR = ROOT.resolve("app/src/main/res");
    private static final Path LANGUAGES_FILE = ROOT.resolve("app/src/main/assets/i18n/languages.json");
    private static final Path LOCALES_CONFIG = RES_DIR.resolve("xml/locales_config.xml");
    private static final Path UPDATE_JSON = ROOT.resolve("update.json");

    private CheckI18n() {
    }

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        boolean strict = false;
        boolean showStatus = false;
        Path statusPath = null;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--strict".equals(arg)) {
                strict = true;
            } else if ("--status".equals(arg)) {
                showStatus = true;
            } else if ("--write-status".equals(arg)) {
                if (++i >= args.length) {
                    System.err.println("--write-status requires a path");
                    System.exit(2);
                    return;
                }
                statusPath = Paths.get(args[i]);
                if (!statusPath.isAbsolute()) {
                    statusPath = ROOT.resolve(statusPath);
                }
            } else if ("--help".equals(arg) || "-h".equals(arg)) {
                printUsage(out);
                return;
            } else {
                System.err.println("Unknown option: " + arg);
                printUsage(System.err);
                System.exit(2);
                return;
            }
        }

        Report report = new Report();
        List<Language> languages = loadLanguages(report);
        if (languages == null) {
            report.print(out);
            return;
        }

        ResourceFile base = parseResources(RES_DIR.resolve("values/strings.xml"), report);
        if (base == null) {
            report.print(out);
            return;
        }
        checkBaseEnglish(report, base);
        checkLegacyBrand(report, base);

        Map<String, ResourceFile> resources = new LinkedHashMap<>();
        resources.put("en", base);
        for (Language language : languages) {
            if ("en".equals(language.tag) || language.qualifier == null) {
                continue;
            }
            ResourceFile resource = parseResources(RES_DIR.resolve("values-" + language.qualifier + "/strings.xml"), report);
            if (resource == null) {
                continue;
            }
            resources.put(language.tag, resource);
            checkLegacyBrand(report, resource);
            checkLocale(report, language.tag, base, resource);
        }

        checkMetadata(report, languages);
        checkUpdateJson(report, languages);

        List<StatusRow> rows = statusRows(languages, resources, base);
        if (showStatus || statusPath != null) {
            printStatus(out, rows);
            out.println();
        }
        if (statusPath != null) {
            writeStatus(statusPath, rows, out, report);
        }

        report.print(out);
        if (!report.errors().isEmpty() || (strict && !report.warnings().isEmpty())) {
            System.exit(1);
        }
    }

    private static void printUsage(PrintStream out) {
        out.println("Usage: java tools/CheckI18n.java [--strict] [--status] " + "[--write-status PATH]");
    }

    static final class Issue {
        final String level;
        final String message;

        Issue(String level, String message) {
            this.level = level;
            this.message = message;
        }
    }

    static final class Report {
        final List<Issue> issues = new ArrayList<>();

        void error(String message) {
            issues.add(new Issue("error", message));
        }

        void warning(String message) {
            issues.add(new Issue("warning", message));
        }

        List<Issue> errors() {
            return issues.stream().filter(issue -> "error".equals(issue.level)).collect(Collectors.toList());
        }

        List<Issue> warnings() {
            return issues.stream().filter(issue -> "warning".equals(issue.level)).collect(Collectors.toList());
        }

        void print(PrintStream out) {
            for (Issue issue : issues) {
                out.println(("error".equals(issue.level) ? "ERROR" : "WARN ") + " " + issue.message);
            }
            out.println();
            out.println(errors().size() + " error(s), " + warnings().size() + " warning(s)");
        }
    }

    static final class Plural {
        final String name;
        final Map<String, String> items = new LinkedHashMap<>();
        boolean translatable = true;

        Plural(String name) {
            this.name = name;
        }
    }

    static final class ResourceFile {
        final Path path;
        final Map<String, String> strings = new LinkedHashMap<>();
        final Map<String, Plural> plurals = new LinkedHashMap<>();
        final Map<String, String> raw = new HashMap<>();
        final Map<String, Map<String, String>> rawPlurals = new HashMap<>();
        final Set<String> untranslatable = new HashSet<>();
        final Set<String> unformatted = new HashSet<>();
        final List<String> errors = new ArrayList<>();

        ResourceFile(Path path) {
            this.path = path;
        }

        Set<String> keys() {
            Set<String> keys = new LinkedHashSet<>(strings.keySet());
            keys.addAll(plurals.keySet());
            return keys;
        }
    }

    static final class Language {
        final String tag;
        final String qualifier;
        final String nativeName;
        final String quality;
        final boolean isSource;
        final List<String> reviewers;

        Language(String tag, String qualifier, String nativeName, String quality, boolean isSource, List<String> reviewers) {
            this.tag = tag;
            this.qualifier = qualifier;
            this.nativeName = nativeName;
            this.quality = quality;
            this.isSource = isSource;
            this.reviewers = reviewers;
        }
    }

    static final class StatusRow {
        final String tag;
        final String nativeName;
        final String quality;
        final String strings;
        final String plurals;
        final double percent;
        final String reviewers;

        StatusRow(String tag, String nativeName, String quality, String strings, String plurals, double percent, String reviewers) {
            this.tag = tag;
            this.nativeName = nativeName;
            this.quality = quality;
            this.strings = strings;
            this.plurals = plurals;
            this.percent = percent;
            this.reviewers = reviewers;
        }
    }

    static final class Placeholder {
        final int index;
        final String conversion;

        Placeholder(int index, String conversion) {
            this.index = index;
            this.conversion = conversion;
        }
    }

    private static Path findRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle.kts"))) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("").toAbsolutePath();
    }

    private static String rel(Path path) {
        try {
            return ROOT.relativize(path.toAbsolutePath()).toString().replace('\\', '/');
        } catch (IllegalArgumentException exception) {
            return path.toString().replace('\\', '/');
        }
    }

    private static String localName(Node node) {
        String name = node.getLocalName();
        return name != null ? name : node.getNodeName();
    }

    private static List<Element> childElements(Element parent) {
        List<Element> elements = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE) {
                elements.add((Element) node);
            }
        }
        return elements;
    }

    private static Document loadDocument(Path path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(path.toFile());
    }

    private static String innerXml(Element element) {
        StringBuilder builder = new StringBuilder();
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
                builder.append(escapeXml(node.getNodeValue()));
            } else if (node.getNodeType() == Node.ELEMENT_NODE) {
                Element child = (Element) node;
                builder.append('<').append(child.getTagName());
                NamedNodeMap attributes = child.getAttributes();
                for (int j = 0; j < attributes.getLength(); j++) {
                    Node attribute = attributes.item(j);
                    builder.append(' ').append(attribute.getNodeName()).append("=\"").append(escapeXml(attribute.getNodeValue())).append('"');
                }
                builder.append('>').append(innerXml(child)).append("</").append(child.getTagName()).append('>');
            }
        }
        return builder.toString();
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static ResourceFile parseResources(Path path, Report report) {
        ResourceFile file = new ResourceFile(path);
        Document document;
        try {
            document = loadDocument(path);
        } catch (Exception exception) {
            report.error(rel(path) + ": invalid XML (" + exception.getMessage() + ")");
            return null;
        }

        Element root = document.getDocumentElement();
        if (!"resources".equals(localName(root))) {
            report.error(rel(path) + ": root element must be <resources>");
            return null;
        }

        for (Element element : childElements(root)) {
            String tag = localName(element);
            if (!"string".equals(tag) && !"plurals".equals(tag)) {
                continue;
            }
            String name = element.getAttribute("name");
            if (name.isEmpty()) {
                file.errors.add("<" + tag + "> without a name");
                continue;
            }
            boolean translatable = !"false".equals(element.getAttribute("translatable"));
            boolean formatted = !"false".equals(element.getAttribute("formatted"));

            if ("string".equals(tag)) {
                if (file.strings.containsKey(name) || file.plurals.containsKey(name)) {
                    file.errors.add("duplicate resource '" + name + "'");
                    continue;
                }
                file.strings.put(name, element.getTextContent());
                file.raw.put(name, innerXml(element));
                if (!translatable) {
                    file.untranslatable.add(name);
                }
                if (!formatted) {
                    file.unformatted.add(name);
                }
                continue;
            }

            if (file.plurals.containsKey(name) || file.strings.containsKey(name)) {
                file.errors.add("duplicate resource '" + name + "'");
                continue;
            }
            Plural plural = new Plural(name);
            Map<String, String> rawItems = new LinkedHashMap<>();
            for (Element item : childElements(element)) {
                if (!"item".equals(localName(item))) {
                    continue;
                }
                String quantity = item.getAttribute("quantity");
                if (quantity.isEmpty()) {
                    file.errors.add("plural '" + name + "' has an item without quantity");
                    continue;
                }
                if (plural.items.containsKey(quantity)) {
                    file.errors.add("plural '" + name + "' has duplicate quantity '" + quantity + "'");
                    continue;
                }
                if (!VALID_QUANTITIES.contains(quantity)) {
                    file.errors.add("plural '" + name + "' has invalid quantity '" + quantity + "'");
                }
                plural.items.put(quantity, item.getTextContent());
                rawItems.put(quantity, innerXml(item));
            }
            file.plurals.put(name, plural);
            file.rawPlurals.put(name, rawItems);
            if (!translatable) {
                file.untranslatable.add(name);
            }
            if (!formatted) {
                file.unformatted.add(name);
            }
        }

        for (String message : file.errors) {
            report.error(rel(path) + ": " + message);
        }
        return file;
    }

    static List<Placeholder> placeholders(String text) {
        List<Placeholder> tokens = new ArrayList<>();
        int nextIndex = 1;
        Matcher matcher = PLACEHOLDER_RE.matcher(text.replace("%%", ""));
        while (matcher.find()) {
            String indexText = matcher.group(1);
            int index = indexText != null ? Integer.parseInt(indexText) : nextIndex;
            tokens.add(new Placeholder(index, matcher.group(5)));
            nextIndex = Math.max(nextIndex, index) + 1;
        }
        return tokens;
    }

    static List<String> placeholderSignature(String text) {
        List<String> signature = new ArrayList<>();
        for (Placeholder token : placeholders(text)) {
            signature.add("%" + token.index + "$" + token.conversion);
        }
        return signature;
    }

    static List<String> htmlTags(String text) {
        List<String> tags = new ArrayList<>();
        Matcher matcher = TAG_RE.matcher(text);
        while (matcher.find()) {
            String opening = matcher.group(1);
            String closing = matcher.group(2);
            if (opening != null) {
                tags.add(opening.toLowerCase(Locale.ROOT));
            } else if (closing != null) {
                tags.add("/" + closing.toLowerCase(Locale.ROOT));
            }
        }
        Collections.sort(tags);
        return tags;
    }

    private static boolean allPositional(String text) {
        Matcher matcher = PLACEHOLDER_RE.matcher(text);
        while (matcher.find()) {
            if (matcher.group(1) == null) {
                return false;
            }
        }
        return true;
    }

    private static void validatePlaceholders(Report report, String where, String baseText, String translatedText, String baseRaw, String translatedRaw) {
        List<String> baseSignature = placeholderSignature(baseText);
        List<String> translatedSignature = placeholderSignature(translatedText);
        if (!baseSignature.equals(translatedSignature)) {
            report.error(where + ": placeholder mismatch (base " + display(baseSignature) + ", translation " + display(translatedSignature) + ")");
        }

        String baseTags = String.valueOf(htmlTags(baseRaw != null ? baseRaw : baseText));
        String translatedTags = String.valueOf(htmlTags(translatedRaw != null ? translatedRaw : translatedText));
        if (!baseTags.equals(translatedTags)) {
            report.error(where + ": HTML tag mismatch (base " + baseTags + ", translation " + translatedTags + ")");
        }

        if (placeholders(baseText).size() > 1 && allPositional(baseText) && !allPositional(translatedText)) {
            report.warning(where + ": use positional placeholders (%1$s) when a " + "string has two or more arguments");
        }
    }

    private static String display(List<String> values) {
        return values.isEmpty() ? "none" : values.toString();
    }

    private static void checkUntranslatable(Report report, String tag, ResourceFile base, ResourceFile locale) {
        for (String name : new TreeSet<>(locale.untranslatable)) {
            if (base.untranslatable.contains(name)) {
                continue;
            }
            if (base.keys().contains(name)) {
                report.error(rel(locale.path) + ": '" + name + "' is translatable in the base language but marked " + "translatable=\"false\"");
            }
        }
        for (String name : new TreeSet<>(intersection(base.untranslatable, locale.keys()))) {
            report.warning(rel(locale.path) + ": '" + name + "' is marked translatable=\"false\" in the base language " + "but has a " + tag + " translation");
        }
        Set<String> translatableKeys = new HashSet<>(base.keys());
        translatableKeys.removeAll(base.untranslatable);
        for (String name : new TreeSet<>(intersection(translatableKeys, locale.untranslatable))) {
            report.error(rel(locale.path) + ": '" + name + "' must not be marked translatable=\"false\"");
        }
    }

    static void checkLocale(Report report, String tag, ResourceFile base, ResourceFile locale) {
        Set<String> missingStrings = new TreeSet<>(base.strings.keySet());
        missingStrings.removeAll(locale.strings.keySet());
        Set<String> extraStrings = new TreeSet<>(locale.strings.keySet());
        extraStrings.removeAll(base.strings.keySet());
        Set<String> missingPlurals = new TreeSet<>(base.plurals.keySet());
        missingPlurals.removeAll(locale.plurals.keySet());
        Set<String> extraPlurals = new TreeSet<>(locale.plurals.keySet());
        extraPlurals.removeAll(base.plurals.keySet());

        for (String name : missingStrings) {
            report.error(rel(locale.path) + ": missing string '" + name + "'");
        }
        for (String name : missingPlurals) {
            report.error(rel(locale.path) + ": missing plurals '" + name + "'");
        }
        for (String name : extraStrings) {
            report.error(rel(locale.path) + ": string '" + name + "' does not exist in the base");
        }
        for (String name : extraPlurals) {
            report.error(rel(locale.path) + ": plurals '" + name + "' does not exist in the base");
        }

        checkUntranslatable(report, tag, base, locale);

        for (String name : new TreeSet<>(intersection(base.strings.keySet(), locale.strings.keySet()))) {
            String baseText = base.strings.get(name);
            String translated = locale.strings.get(name);
            String where = rel(locale.path) + ": '" + name + "'";
            if (!baseText.trim().isEmpty() && translated.trim().isEmpty()) {
                report.error(where + ": empty translation");
                continue;
            }
            if (!base.untranslatable.contains(name) && !base.unformatted.contains(name) && !locale.unformatted.contains(name)) {
                validatePlaceholders(report, where, baseText, translated, base.raw.get(name), locale.raw.get(name));
            }
        }

        for (String name : new TreeSet<>(intersection(base.plurals.keySet(), locale.plurals.keySet()))) {
            Plural basePlural = base.plurals.get(name);
            Plural translatedPlural = locale.plurals.get(name);
            String where = rel(locale.path) + ": plurals '" + name + "'";
            if (!translatedPlural.items.containsKey("other")) {
                report.error(where + ": missing required quantity 'other'");
            }
            if (!basePlural.items.containsKey("other")) {
                report.error(rel(base.path) + ": plurals '" + name + "' is missing 'other'");
            }
            for (String quantity : new TreeSet<>(basePlural.items.keySet())) {
                if (!translatedPlural.items.containsKey(quantity)) {
                    if ("one".equals(quantity) && translatedPlural.items.containsKey("other")) {
                        continue;
                    }
                    report.warning(where + ": quantity '" + quantity + "' is not translated");
                }
            }
            for (Map.Entry<String, String> entry : new TreeMap<>(translatedPlural.items).entrySet()) {
                String quantity = entry.getKey();
                String text = entry.getValue();
                if (text.trim().isEmpty()) {
                    report.error(where + ": quantity '" + quantity + "' is empty");
                    continue;
                }
                String baseText = basePlural.items.containsKey(quantity) ? basePlural.items.get(quantity) : basePlural.items.getOrDefault("other", "");
                if (!baseText.isEmpty() && !base.unformatted.contains(name) && !locale.unformatted.contains(name)) {
                    validatePlaceholders(report, where + " (" + quantity + ")", baseText, text, base.rawPlurals.getOrDefault(name, Collections.emptyMap()).get(quantity), locale.rawPlurals.getOrDefault(name, Collections.emptyMap()).get(quantity));
                }
            }
        }
    }

    private static Object readJson(Path path, Report report) {
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }
            return JsonParser.parse(text);
        } catch (NoSuchFileException exception) {
            report.error(rel(path) + ": file not found");
        } catch (IOException exception) {
            report.error(rel(path) + ": cannot read file (" + exception.getMessage() + ")");
        } catch (IllegalArgumentException exception) {
            report.error(rel(path) + ": invalid JSON (" + exception.getMessage() + ")");
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value) {
        return value instanceof List ? (List<Object>) value : null;
    }

    private static String asString(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static boolean asBoolean(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static List<Language> loadLanguages(Report report) {
        Object data = readJson(LANGUAGES_FILE, report);
        Map<String, Object> root = asObject(data);
        if (root == null) {
            if (data != null) {
                report.error(rel(LANGUAGES_FILE) + ": expected a JSON object");
            }
            return null;
        }
        List<Object> entries = asList(root.get("languages"));
        if (entries == null || entries.isEmpty()) {
            report.error(rel(LANGUAGES_FILE) + ": 'languages' must be a non-empty list");
            return null;
        }

        List<Language> languages = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < entries.size(); index++) {
            Object rawEntry = entries.get(index);
            String where = rel(LANGUAGES_FILE) + ": languages[" + index + "]";
            Map<String, Object> entry = asObject(rawEntry);
            if (entry == null) {
                report.error(where + ": expected an object");
                continue;
            }
            String tag = asString(entry.get("tag"));
            if (tag == null || !BCP47_RE.matcher(tag).matches()) {
                report.error(where + ": invalid language tag " + String.valueOf(tag));
                continue;
            }
            if (!seen.add(tag)) {
                report.error(where + ": duplicate language tag '" + tag + "'");
                continue;
            }

            Object qualifierValue = entry.get("resourceQualifier");
            String qualifier = null;
            if (qualifierValue != null) {
                if (qualifierValue instanceof String) {
                    qualifier = (String) qualifierValue;
                } else {
                    report.error(where + ": resourceQualifier must be a string or null");
                }
            }

            String quality = asString(entry.get("quality"));
            if (quality == null || !VALID_QUALITIES.contains(quality)) {
                report.error(where + ": quality must be one of " + new TreeSet<>(VALID_QUALITIES));
                quality = "machine";
            }

            String nativeName = asString(entry.get("nativeName"));
            if (nativeName == null || nativeName.trim().isEmpty()) {
                report.error(where + ": nativeName is required");
                nativeName = tag;
            }

            List<String> reviewers = new ArrayList<>();
            Object reviewersValue = entry.get("reviewers");
            if (reviewersValue != null) {
                List<Object> reviewerList = asList(reviewersValue);
                if (reviewerList == null) {
                    report.error(where + ": reviewers must be a list of non-empty strings");
                } else {
                    for (Object reviewerValue : reviewerList) {
                        String reviewer = asString(reviewerValue);
                        if (reviewer == null || reviewer.trim().isEmpty()) {
                            report.error(where + ": reviewers must be a list of non-empty strings");
                        } else {
                            reviewers.add(reviewer);
                        }
                    }
                }
            }

            boolean isSource = asBoolean(entry.get("isSource"));
            if ("human".equals(quality) && reviewers.isEmpty() && !isSource) {
                report.error(where + ": human translations require at least one reviewer");
            }
            languages.add(new Language(tag, qualifier, nativeName, quality, isSource, reviewers));
        }

        long sourceCount = languages.stream().filter(language -> language.isSource).count();
        if (sourceCount != 1) {
            report.error(rel(LANGUAGES_FILE) + ": exactly one language must set isSource=true (found " + sourceCount + ")");
        }
        for (Language language : languages) {
            if (language.isSource && !"human".equals(language.quality)) {
                report.error(rel(LANGUAGES_FILE) + ": source language '" + language.tag + "' must be human");
            }
        }
        return languages;
    }

    private static String expectedQualifier(String tag) {
        if ("en".equals(tag)) {
            return null;
        }
        String[] parts = tag.split("-");
        if (parts.length == 2 && parts[1].length() == 2 && parts[1].matches("[A-Za-z]{2}")) {
            return parts[0] + "-r" + parts[1].toUpperCase(Locale.ROOT);
        }
        return tag;
    }

    private static void checkMetadata(Report report, List<Language> languages) {
        Set<String> declaredTags = languages.stream().map(language -> language.tag).collect(Collectors.toCollection(TreeSet::new));
        Set<String> configTags = new TreeSet<>();

        if (!Files.exists(LOCALES_CONFIG)) {
            report.error(rel(LOCALES_CONFIG) + ": file not found");
        } else {
            try {
                Document document = loadDocument(LOCALES_CONFIG);
                for (Element element : childElements(document.getDocumentElement())) {
                    if (!"locale".equals(localName(element))) {
                        continue;
                    }
                    String name = element.getAttributeNS(ANDROID_NS, "name");
                    if (name == null || name.isEmpty()) {
                        NamedNodeMap attributes = element.getAttributes();
                        for (int i = 0; i < attributes.getLength(); i++) {
                            Node attribute = attributes.item(i);
                            if ("name".equals(localName(attribute))) {
                                name = attribute.getNodeValue();
                                break;
                            }
                        }
                    }
                    if (name != null && !name.isEmpty()) {
                        configTags.add(name);
                    }
                }
            } catch (Exception exception) {
                report.error(rel(LOCALES_CONFIG) + ": invalid XML (" + exception.getMessage() + ")");
            }
        }

        for (String tag : new TreeSet<>(difference(declaredTags, configTags))) {
            report.error(rel(LOCALES_CONFIG) + ": missing locale '" + tag + "'");
        }
        for (String tag : new TreeSet<>(difference(configTags, declaredTags))) {
            report.error(rel(LOCALES_CONFIG) + ": locale '" + tag + "' is not declared in languages.json");
        }

        Set<String> declaredDirs = new HashSet<>();
        for (Language language : languages) {
            String expected = expectedQualifier(language.tag);
            if (!Objects.equals(language.qualifier, expected)) {
                report.error(rel(LANGUAGES_FILE) + ": language '" + language.tag + "' should use resourceQualifier " + String.valueOf(expected) + ", found " + String.valueOf(language.qualifier));
            }
            String dirName;
            Path path;
            if (language.qualifier == null) {
                dirName = "values";
                path = RES_DIR.resolve("values/strings.xml");
            } else {
                dirName = "values-" + language.qualifier;
                path = RES_DIR.resolve(dirName).resolve("strings.xml");
            }
            declaredDirs.add(dirName);
            if (!Files.exists(path)) {
                report.error(rel(LANGUAGES_FILE) + ": resource file for '" + language.tag + "' does not exist (" + rel(path) + ")");
            }
        }

        if (!Files.isDirectory(RES_DIR)) {
            report.error(rel(RES_DIR) + ": resource directory not found");
            return;
        }
        try (Stream<Path> stream = Files.list(RES_DIR)) {
            List<Path> directories = stream.filter(Files::isDirectory).sorted().collect(Collectors.toList());
            for (Path directory : directories) {
                String name = directory.getFileName().toString();
                if (!name.startsWith("values")) {
                    continue;
                }
                if (!Files.exists(directory.resolve("strings.xml"))) {
                    continue;
                }
                if (!declaredDirs.contains(name)) {
                    report.error(rel(directory) + ": locale directory is not declared in languages.json");
                }
            }
        } catch (IOException exception) {
            report.error(rel(RES_DIR) + ": cannot list directory (" + exception.getMessage() + ")");
        }
    }

    private static void checkUpdateJson(Report report, List<Language> languages) {
        Object data = readJson(UPDATE_JSON, report);
        Map<String, Object> root = asObject(data);
        if (root == null) {
            if (data != null) {
                report.error(rel(UPDATE_JSON) + ": expected a JSON object");
            }
            return;
        }
        Object content = root.get("updateContent");
        if (content instanceof String) {
            report.warning(rel(UPDATE_JSON) + ": legacy single-language updateContent; use an object " + "keyed by language tag");
            return;
        }
        Map<String, Object> bodies = asObject(content);
        if (bodies == null) {
            report.error(rel(UPDATE_JSON) + ": updateContent must be an object or string");
            return;
        }
        Object english = bodies.get("en");
        if (!(english instanceof String) || ((String) english).trim().isEmpty()) {
            report.error(rel(UPDATE_JSON) + ": updateContent must provide an 'en' fallback");
        }
        for (Map.Entry<String, Object> entry : bodies.entrySet()) {
            String key = entry.getKey();
            if (!BCP47_RE.matcher(key).matches()) {
                report.error(rel(UPDATE_JSON) + ": invalid updateContent key '" + key + "'");
            }
            if (!(entry.getValue() instanceof String) || ((String) entry.getValue()).trim().isEmpty()) {
                report.error(rel(UPDATE_JSON) + ": updateContent['" + key + "'] must be non-empty");
            }
        }
        Set<String> declaredTags = languages.stream().map(language -> language.tag).collect(Collectors.toCollection(TreeSet::new));
        for (String tag : new TreeSet<>(difference(declaredTags, bodies.keySet()))) {
            report.warning(rel(UPDATE_JSON) + ": updateContent has no '" + tag + "' body; the app will fall back to English");
        }
    }

    static void checkLegacyBrand(Report report, ResourceFile resource) {
        for (Map.Entry<String, String> entry : new TreeMap<>(resource.strings).entrySet()) {
            for (String brand : LEGACY_BRANDS) {
                if (entry.getValue().contains(brand)) {
                    report.warning(rel(resource.path) + ": '" + entry.getKey() + "' uses the legacy brand KigHelper; use the " + "localized app name instead");
                    break;
                }
            }
        }
        for (Map.Entry<String, Plural> pluralEntry : new TreeMap<>(resource.plurals).entrySet()) {
            for (Map.Entry<String, String> item : new TreeMap<>(pluralEntry.getValue().items).entrySet()) {
                for (String brand : LEGACY_BRANDS) {
                    if (item.getValue().contains(brand)) {
                        report.warning(rel(resource.path) + ": plurals '" + pluralEntry.getKey() + "' (" + item.getKey() + ") uses the legacy brand KigHelper; use the " + "localized app name instead");
                        break;
                    }
                }
            }
        }
    }

    private static void checkBaseEnglish(Report report, ResourceFile base) {
        for (Map.Entry<String, String> entry : new TreeMap<>(base.strings).entrySet()) {
            if (CJK_RE.matcher(entry.getValue()).find()) {
                report.warning(rel(base.path) + ": '" + entry.getKey() + "' contains CJK characters in the English base");
            }
        }
        for (Map.Entry<String, Plural> pluralEntry : new TreeMap<>(base.plurals).entrySet()) {
            for (Map.Entry<String, String> item : new TreeMap<>(pluralEntry.getValue().items).entrySet()) {
                if (CJK_RE.matcher(item.getValue()).find()) {
                    report.warning(rel(base.path) + ": plurals '" + pluralEntry.getKey() + "' (" + item.getKey() + ") contains CJK characters in the English base");
                }
            }
        }
    }

    private static List<StatusRow> statusRows(List<Language> languages, Map<String, ResourceFile> resources, ResourceFile base) {
        List<StatusRow> rows = new ArrayList<>();
        int baseStrings = base.strings.size();
        int basePlurals = base.plurals.size();
        int total = baseStrings + basePlurals;
        for (Language language : languages) {
            ResourceFile resource = resources.get(language.tag);
            if (resource == null) {
                continue;
            }
            int translatedStrings = intersection(base.strings.keySet(), resource.strings.keySet()).size();
            int translatedPlurals = intersection(base.plurals.keySet(), resource.plurals.keySet()).size();
            int translated = translatedStrings + translatedPlurals;
            double percent = total == 0 ? 0 : translated * 100.0 / total;
            String reviewers = language.reviewers.isEmpty() ? "\u2014" : String.join(", ", language.reviewers);
            rows.add(new StatusRow(language.tag, language.nativeName, language.quality, translatedStrings + "/" + baseStrings, translatedPlurals + "/" + basePlurals, percent, reviewers));
        }
        return rows;
    }

    private static void printStatus(PrintStream out, List<StatusRow> rows) {
        out.println("Language  Quality  Strings     Plurals   Complete  Reviewers");
        out.println("--------  -------  ----------  --------  --------  ---------");
        for (StatusRow row : rows) {
            out.printf(Locale.ROOT, "%-8s  %-7s  %-10s  %-8s  %7.1f%%  %s%n", row.tag, row.quality, row.strings, row.plurals, row.percent, row.reviewers);
        }
    }

    private static void writeStatus(Path path, List<StatusRow> rows, PrintStream out, Report report) {
        List<String> lines = new ArrayList<>();
        lines.add("# Translation status");
        lines.add("");
        lines.add("> Generated by the i18n checker. Run " + "`python tools/check_i18n.py --write-status docs/i18n/STATUS.md`");
        lines.add("> or `java tools/CheckI18n.java --write-status " + "docs/i18n/STATUS.md`.");
        lines.add("> Do not edit by hand; update the resources and rerun the command.");
        lines.add("");
        lines.add("| Language | Native name | Quality | Strings | Plurals | " + "Complete | Reviewers |");
        lines.add("|---|---|---|---|---|---|---|");
        for (StatusRow row : rows) {
            lines.add(String.format(Locale.ROOT, "| `%s` | %s | %s | %s | %s | %.1f%% | %s |", row.tag, row.nativeName, row.quality, row.strings, row.plurals, row.percent, row.reviewers));
        }
        lines.add("");
        lines.add("`machine` means the text was produced by a machine or AI and " + "has not been reviewed by a native speaker. See " + "[CONTRIBUTING.md](CONTRIBUTING.md) for the review process.");
        lines.add("");
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, String.join("\n", lines), StandardCharsets.UTF_8);
            out.println("Wrote " + rel(path));
        } catch (IOException exception) {
            report.error(rel(path) + ": cannot write file (" + exception.getMessage() + ")");
        }
    }

    private static Set<String> intersection(Collection<String> first, Collection<String> second) {
        Set<String> result = new HashSet<>(first);
        result.retainAll(second);
        return result;
    }

    private static Set<String> difference(Collection<String> first, Collection<String> second) {
        Set<String> result = new HashSet<>(first);
        result.removeAll(second);
        return result;
    }

    /**
     * Minimal JSON parser so the checker only needs a JDK.
     */
    static final class JsonParser {
        private final String text;
        private int position;

        private JsonParser(String text) {
            this.text = text;
        }

        static Object parse(String text) {
            JsonParser parser = new JsonParser(text);
            Object value = parser.readValue();
            parser.skipWhitespace();
            if (parser.position != text.length()) {
                throw parser.error("trailing data");
            }
            return value;
        }

        private Object readValue() {
            skipWhitespace();
            if (position >= text.length()) {
                throw error("unexpected end of input");
            }
            char current = text.charAt(position);
            if (current == '{') {
                return readObject();
            }
            if (current == '[') {
                return readArray();
            }
            if (current == '"') {
                return readString();
            }
            if (current == 't') {
                expect("true");
                return Boolean.TRUE;
            }
            if (current == 'f') {
                expect("false");
                return Boolean.FALSE;
            }
            if (current == 'n') {
                expect("null");
                return null;
            }
            if (current == '-' || (current >= '0' && current <= '9')) {
                return readNumber();
            }
            throw error("unexpected character '" + current + "'");
        }

        private Map<String, Object> readObject() {
            Map<String, Object> object = new LinkedHashMap<>();
            position++;
            skipWhitespace();
            if (peek('}')) {
                position++;
                return object;
            }
            while (true) {
                skipWhitespace();
                if (!peek('"')) {
                    throw error("expected object key");
                }
                String key = readString();
                skipWhitespace();
                if (!peek(':')) {
                    throw error("expected ':'");
                }
                position++;
                object.put(key, readValue());
                skipWhitespace();
                if (peek('}')) {
                    position++;
                    return object;
                }
                if (!peek(',')) {
                    throw error("expected ',' or '}'");
                }
                position++;
            }
        }

        private List<Object> readArray() {
            List<Object> array = new ArrayList<>();
            position++;
            skipWhitespace();
            if (peek(']')) {
                position++;
                return array;
            }
            while (true) {
                array.add(readValue());
                skipWhitespace();
                if (peek(']')) {
                    position++;
                    return array;
                }
                if (!peek(',')) {
                    throw error("expected ',' or ']'");
                }
                position++;
            }
        }

        private String readString() {
            position++;
            StringBuilder builder = new StringBuilder();
            while (position < text.length()) {
                char current = text.charAt(position++);
                if (current == '"') {
                    return builder.toString();
                }
                if (current != '\\') {
                    builder.append(current);
                    continue;
                }
                if (position >= text.length()) {
                    throw error("unterminated escape");
                }
                char escaped = text.charAt(position++);
                switch (escaped) {
                    case '"':
                        builder.append('"');
                        break;
                    case '\\':
                        builder.append('\\');
                        break;
                    case '/':
                        builder.append('/');
                        break;
                    case 'b':
                        builder.append('\b');
                        break;
                    case 'f':
                        builder.append('\f');
                        break;
                    case 'n':
                        builder.append('\n');
                        break;
                    case 'r':
                        builder.append('\r');
                        break;
                    case 't':
                        builder.append('\t');
                        break;
                    case 'u':
                        if (position + 4 > text.length()) {
                            throw error("invalid unicode escape");
                        }
                        String hex = text.substring(position, position + 4);
                        position += 4;
                        try {
                            builder.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException exception) {
                            throw error("invalid unicode escape");
                        }
                        break;
                    default:
                        throw error("invalid escape '\\" + escaped + "'");
                }
            }
            throw error("unterminated string");
        }

        private Object readNumber() {
            Matcher matcher = NUMBER_RE.matcher(text);
            matcher.region(position, text.length());
            if (!matcher.lookingAt()) {
                throw error("invalid number");
            }
            String token = matcher.group();
            position = matcher.end();
            if (token.contains(".") || token.contains("e") || token.contains("E")) {
                return Double.parseDouble(token);
            }
            return Long.parseLong(token);
        }

        private void skipWhitespace() {
            while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
                position++;
            }
        }

        private boolean peek(char expected) {
            return position < text.length() && text.charAt(position) == expected;
        }

        private void expect(String literal) {
            if (!text.startsWith(literal, position)) {
                throw error("expected '" + literal + "'");
            }
            position += literal.length();
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException("at position " + position + ": " + message);
        }
    }
}
