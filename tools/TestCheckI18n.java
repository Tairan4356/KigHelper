import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Dependency-free parity tests for tools/CheckI18n.java.
 *
 * <pre>
 *   javac -d tools/build tools/CheckI18n.java tools/TestCheckI18n.java
 *   java -cp tools/build TestCheckI18n
 * </pre>
 */
public final class TestCheckI18n {
    private static int passed;

    private TestCheckI18n() {
    }

    public static void main(String[] args) {
        testPositional();
        testImplicit();
        testEscapedPercent();
        testDateConversion();
        testMissingKey();
        testPlaceholderMismatch();
        testPluralMissingOther();
        testHtmlTagMismatch();
        testLegacyBrandWarning();
        System.out.println("OK (" + passed + " tests)");
    }

    private static void testPositional() {
        assertEquals(List.of("%1$s", "%2$d"), CheckI18n.placeholderSignature("%1$s and %2$d"), "positional placeholders");
        passed++;
    }

    private static void testImplicit() {
        assertEquals(List.of("%1$s", "%2$d"), CheckI18n.placeholderSignature("%s %d"), "implicit placeholders");
        passed++;
    }

    private static void testEscapedPercent() {
        assertEquals(List.of(), CheckI18n.placeholderSignature("100%%"), "escaped percent");
        passed++;
    }

    private static void testDateConversion() {
        assertEquals(List.of("%1$tY"), CheckI18n.placeholderSignature("%1$tY"), "date conversion");
        passed++;
    }

    private static void testMissingKey() {
        CheckI18n.Report report = new CheckI18n.Report();
        CheckI18n.ResourceFile base = resource();
        base.strings.put("a", "A");
        base.strings.put("b", "B");
        base.raw.put("a", "A");
        base.raw.put("b", "B");
        CheckI18n.ResourceFile locale = resource();
        locale.strings.put("a", "A");
        locale.raw.put("a", "A");

        CheckI18n.checkLocale(report, "xx", base, locale);
        assertTrue(report.errors().stream().anyMatch(issue -> issue.message.contains("missing string 'b'")), "missing key should be reported");
        passed++;
    }

    private static void testPlaceholderMismatch() {
        CheckI18n.Report report = new CheckI18n.Report();
        CheckI18n.ResourceFile base = resource();
        base.strings.put("a", "Hello %1$s");
        base.raw.put("a", "Hello %1$s");
        CheckI18n.ResourceFile locale = resource();
        locale.strings.put("a", "Hola %2$s");
        locale.raw.put("a", "Hola %2$s");

        CheckI18n.checkLocale(report, "xx", base, locale);
        assertTrue(report.errors().stream().anyMatch(issue -> issue.message.contains("placeholder mismatch")), "placeholder mismatch should be reported");
        passed++;
    }

    private static void testPluralMissingOther() {
        CheckI18n.Report report = new CheckI18n.Report();
        CheckI18n.ResourceFile base = resource();
        base.plurals.put("items", plural("items", "one", "%1$d item", "other", "%1$d items"));
        CheckI18n.ResourceFile locale = resource();
        locale.plurals.put("items", plural("items", "one", "%1$d element"));

        CheckI18n.checkLocale(report, "xx", base, locale);
        assertTrue(report.errors().stream().anyMatch(issue -> issue.message.contains("quantity 'other'")), "missing plural 'other' should be reported");
        passed++;
    }

    private static void testHtmlTagMismatch() {
        CheckI18n.Report report = new CheckI18n.Report();
        CheckI18n.ResourceFile base = resource();
        base.strings.put("a", "Hello");
        base.raw.put("a", "<b>Hello</b>");
        CheckI18n.ResourceFile locale = resource();
        locale.strings.put("a", "Hola");
        locale.raw.put("a", "Hola");

        CheckI18n.checkLocale(report, "xx", base, locale);
        assertTrue(report.errors().stream().anyMatch(issue -> issue.message.contains("HTML tag mismatch")), "HTML tag mismatch should be reported");
        passed++;
    }

    private static void testLegacyBrandWarning() {
        CheckI18n.Report report = new CheckI18n.Report();
        CheckI18n.ResourceFile resource = resource();
        resource.strings.put("a", "KigHelper preset");
        resource.raw.put("a", "KigHelper preset");

        CheckI18n.checkLegacyBrand(report, resource);
        assertTrue(report.warnings().stream().anyMatch(issue -> issue.message.contains("legacy brand")), "legacy brand should be a warning");
        passed++;
    }

    private static CheckI18n.ResourceFile resource() {
        return new CheckI18n.ResourceFile(Paths.get("test.xml"));
    }

    private static CheckI18n.Plural plural(String name, String... quantities) {
        CheckI18n.Plural plural = new CheckI18n.Plural(name);
        for (int i = 0; i + 1 < quantities.length; i += 2) {
            plural.items.put(quantities[i], quantities[i + 1]);
        }
        return plural;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }
}
