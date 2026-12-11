import unittest
from pathlib import Path

import check_i18n as c


def resource(strings, plurals=None, raw=None, raw_plurals=None):
    plurals = plurals or {}
    return c.ResourceFile(
        path=Path("test.xml"),
        strings=strings,
        plurals=plurals,
        raw=raw or dict(strings),
        raw_plurals=raw_plurals
        or {name: dict(plural.items) for name, plural in plurals.items()},
    )


class PlaceholderTests(unittest.TestCase):
    def test_positional(self):
        self.assertEqual(
            c.placeholder_signature("%1$s and %2$d"),
            ["%1$s", "%2$d"],
        )

    def test_implicit(self):
        self.assertEqual(c.placeholder_signature("%s %d"), ["%1$s", "%2$d"])

    def test_escaped_percent(self):
        self.assertEqual(c.placeholder_signature("100%%"), [])

    def test_date_conversion(self):
        self.assertEqual(c.placeholder_signature("%1$tY"), ["%1$tY"])


class LocaleTests(unittest.TestCase):
    def test_missing_key(self):
        report = c.Report()
        base = resource({"a": "A", "b": "B"})
        locale = resource({"a": "A"})
        c.check_locale(report, "xx", base, locale)
        self.assertTrue(any("missing string 'b'" in issue.message for issue in report.errors))

    def test_placeholder_mismatch(self):
        report = c.Report()
        base = resource({"a": "Hello %1$s"})
        locale = resource({"a": "Hola %2$s"})
        c.check_locale(report, "xx", base, locale)
        self.assertTrue(any("placeholder mismatch" in issue.message for issue in report.errors))

    def test_plural_missing_other(self):
        report = c.Report()
        base = resource(
            {},
            {"items": c.Plural("items", {"one": "%1$d item", "other": "%1$d items"})},
        )
        locale = resource(
            {},
            {"items": c.Plural("items", {"one": "%1$d élément"})},
        )
        c.check_locale(report, "xx", base, locale)
        self.assertTrue(any("quantity 'other'" in issue.message for issue in report.errors))

    def test_html_tag_mismatch(self):
        report = c.Report()
        base = resource({"a": "Hello"}, raw={"a": "<b>Hello</b>"})
        locale = resource({"a": "Hola"}, raw={"a": "Hola"})
        c.check_locale(report, "xx", base, locale)
        self.assertTrue(any("HTML tag mismatch" in issue.message for issue in report.errors))

    def test_legacy_brand_warning(self):
        report = c.Report()
        c.check_legacy_brand(report, resource({"a": "KigHelper preset"}))
        self.assertTrue(report.warnings)


if __name__ == "__main__":
    unittest.main()
