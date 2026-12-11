#!/usr/bin/env python3
"""Validate KiguSay Android localization resources.

Checks performed:
  * XML is well-formed and resource names are unique.
  * Every language has the same string/plural keys as the base language.
  * Format placeholders keep the same index, type and count.
  * Plural resources keep the same name and always provide ``other``.
  * ``translatable="false"`` entries are not translated.
  * ``languages.json`` matches ``res/values-*`` and ``locales_config.xml``.
  * ``update.json`` provides a body for every supported language.

Usage:
  python tools/check_i18n.py
  python tools/check_i18n.py --strict
  python tools/check_i18n.py --status
  python tools/check_i18n.py --write-status docs/i18n/STATUS.md

The script only uses the Python standard library.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable

ROOT = Path(__file__).resolve().parents[1]
RES_DIR = ROOT / "app" / "src" / "main" / "res"
LANGUAGES_FILE = ROOT / "app" / "src" / "main" / "assets" / "i18n" / "languages.json"
LOCALES_CONFIG = RES_DIR / "xml" / "locales_config.xml"
UPDATE_JSON = ROOT / "update.json"

PLACEHOLDER_RE = re.compile(
    r"%(?:(\d+)\$)?([-+0#,(]*)(\d+)?(?:\.(\d+))?([tT][A-Za-z]|[A-Za-z])"
)
TAG_RE = re.compile(r"<([A-Za-z][A-Za-z0-9_.-]*)(?:\s[^<>]*)?>|</([A-Za-z][A-Za-z0-9_.-]*)\s*>")
CJK_RE = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\u3040-\u30ff\uac00-\ud7af]")
BCP47_RE = re.compile(r"^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8})*$")
VALID_QUALITIES = {"human", "machine"}
VALID_QUANTITIES = {"zero", "one", "two", "few", "many", "other"}
LEGACY_BRANDS = ("KigHelper", "Kighelper", "kighelper")


@dataclass
class Plural:
    name: str
    items: dict[str, str]
    translatable: bool = True


@dataclass
class ResourceFile:
    path: Path
    strings: dict[str, str] = field(default_factory=dict)
    plurals: dict[str, Plural] = field(default_factory=dict)
    raw: dict[str, str] = field(default_factory=dict)
    raw_plurals: dict[str, dict[str, str]] = field(default_factory=dict)
    untranslatable: set[str] = field(default_factory=set)
    unformatted: set[str] = field(default_factory=set)
    errors: list[str] = field(default_factory=list)

    @property
    def keys(self) -> set[str]:
        return set(self.strings) | set(self.plurals)


@dataclass
class Language:
    tag: str
    qualifier: str | None
    native_name: str
    quality: str
    is_source: bool
    reviewers: list[str]


@dataclass
class Issue:
    level: str  # "error" or "warning"
    message: str


class Report:
    def __init__(self) -> None:
        self.issues: list[Issue] = []

    def error(self, message: str) -> None:
        self.issues.append(Issue("error", message))

    def warning(self, message: str) -> None:
        self.issues.append(Issue("warning", message))

    @property
    def errors(self) -> list[Issue]:
        return [i for i in self.issues if i.level == "error"]

    @property
    def warnings(self) -> list[Issue]:
        return [i for i in self.issues if i.level == "warning"]

    def print(self) -> None:
        for issue in self.issues:
            prefix = "ERROR" if issue.level == "error" else "WARN "
            print(f"{prefix} {issue.message}")
        print()
        print(f"{len(self.errors)} error(s), {len(self.warnings)} warning(s)")


def local_name(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def read_json(path: Path, report: Report) -> object | None:
    try:
        with path.open("r", encoding="utf-8") as handle:
            return json.load(handle)
    except FileNotFoundError:
        report.error(f"{path.relative_to(ROOT)}: file not found")
    except json.JSONDecodeError as exc:
        report.error(f"{path.relative_to(ROOT)}: invalid JSON ({exc})")
    return None


def inner_xml(element: ET.Element) -> str:
    """Serialize a resource element's text and child tags without the wrapper."""
    parts = [element.text or ""]
    for child in element:
        parts.append(ET.tostring(child, encoding="unicode"))
    return "".join(parts)


def parse_resources(path: Path, report: Report) -> ResourceFile | None:
    file_report = ResourceFile(path=path)
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        report.error(f"{rel(path)}: invalid XML ({exc})")
        return None
    if local_name(root.tag) != "resources":
        report.error(f"{rel(path)}: root element must be <resources>")
        return None

    for element in root:
        tag = local_name(element.tag)
        if tag not in {"string", "plurals"}:
            continue
        name = element.get("name")
        if not name:
            report.error(f"{rel(path)}: <{tag}> without a name")
            continue
        translatable = element.get("translatable", "true") != "false"

        if tag == "string":
            if name in file_report.strings or name in file_report.plurals:
                file_report.errors.append(f"duplicate resource '{name}'")
                continue
            file_report.strings[name] = "".join(element.itertext())
            file_report.raw[name] = inner_xml(element)
            if not translatable:
                file_report.untranslatable.add(name)
            if element.get("formatted") == "false":
                file_report.unformatted.add(name)
            continue

        if name in file_report.plurals or name in file_report.strings:
            file_report.errors.append(f"duplicate resource '{name}'")
            continue
        items: dict[str, str] = {}
        raw_items: dict[str, str] = {}
        for item in element:
            if local_name(item.tag) != "item":
                continue
            quantity = item.get("quantity")
            if not quantity:
                file_report.errors.append(f"plural '{name}' has an item without quantity")
                continue
            if quantity in items:
                file_report.errors.append(f"plural '{name}' has duplicate quantity '{quantity}'")
                continue
            if quantity not in VALID_QUANTITIES:
                file_report.errors.append(f"plural '{name}' has invalid quantity '{quantity}'")
            items[quantity] = "".join(item.itertext())
            raw_items[quantity] = inner_xml(item)
        file_report.plurals[name] = Plural(
            name=name, items=items, translatable=translatable
        )
        file_report.raw_plurals[name] = raw_items
        if not translatable:
            file_report.untranslatable.add(name)
        if element.get("formatted") == "false":
            file_report.unformatted.add(name)

    for message in file_report.errors:
        report.error(f"{rel(path)}: {message}")
    return file_report


def rel(path: Path) -> str:
    try:
        return path.relative_to(ROOT).as_posix()
    except ValueError:
        return str(path)


def placeholders(text: str) -> list[tuple[int, str]]:
    """Return (argument index, conversion) pairs, resolving implicit indexes."""
    tokens: list[tuple[int, str]] = []
    next_index = 1
    for match in PLACEHOLDER_RE.finditer(text.replace("%%", "")):
        index_text, conversion = match.group(1), match.group(5)
        if index_text is not None:
            index = int(index_text)
        else:
            index = next_index
        tokens.append((index, conversion))
        next_index = max(next_index, index) + 1
    return tokens


def placeholder_signature(text: str) -> list[str]:
    return [f"%{index}${conversion}" for index, conversion in placeholders(text)]


def html_tags(text: str) -> list[str]:
    tags: list[str] = []
    for match in TAG_RE.finditer(text):
        opening, closing = match.group(1), match.group(2)
        if opening:
            tags.append(opening.lower())
        elif closing:
            tags.append("/" + closing.lower())
    return sorted(tags)


def validate_placeholders(
    report: Report,
    where: str,
    base_text: str,
    translated_text: str,
    base_raw: str | None = None,
    translated_raw: str | None = None,
) -> None:
    base_tokens = placeholders(base_text)
    translated_tokens = placeholders(translated_text)
    base_signature = placeholder_signature(base_text)
    translated_signature = placeholder_signature(translated_text)
    if base_signature != translated_signature:
        report.error(
            f"{where}: placeholder mismatch (base {base_signature or 'none'}, "
            f"translation {translated_signature or 'none'})"
        )
    if base_raw is None:
        base_raw = base_text
    if translated_raw is None:
        translated_raw = translated_text
    if html_tags(base_raw) != html_tags(translated_raw):
        report.error(
            f"{where}: HTML tag mismatch (base {html_tags(base_raw)}, "
            f"translation {html_tags(translated_raw)})"
        )
    if len(base_tokens) > 1:
        base_positional = all(m.group(1) for m in PLACEHOLDER_RE.finditer(base_text))
        translated_positional = all(
            m.group(1) for m in PLACEHOLDER_RE.finditer(translated_text)
        )
        if base_positional and not translated_positional:
            report.warning(
                f"{where}: use positional placeholders (%1$s) when a string has "
                "two or more arguments"
            )


def check_untranslatable(
    report: Report, tag: str, base: ResourceFile, locale: ResourceFile
) -> None:
    for name in sorted(locale.untranslatable):
        if name in base.untranslatable:
            continue
        if name in base.keys:
            report.error(
                f"{rel(locale.path)}: '{name}' is translatable in the base language "
                "but marked translatable=\"false\""
            )
    for name in sorted(base.untranslatable & locale.keys):
        report.warning(
            f"{rel(locale.path)}: '{name}' is marked translatable=\"false\" in the "
            f"base language but has a {tag} translation"
        )
    for name in sorted((base.keys - base.untranslatable) & locale.untranslatable):
        report.error(
            f"{rel(locale.path)}: '{name}' must not be marked translatable=\"false\""
        )


def check_locale(
    report: Report, tag: str, base: ResourceFile, locale: ResourceFile
) -> None:
    missing_strings = sorted(set(base.strings) - set(locale.strings))
    extra_strings = sorted(set(locale.strings) - set(base.strings))
    missing_plurals = sorted(set(base.plurals) - set(locale.plurals))
    extra_plurals = sorted(set(locale.plurals) - set(base.plurals))

    for name in missing_strings:
        report.error(f"{rel(locale.path)}: missing string '{name}'")
    for name in missing_plurals:
        report.error(f"{rel(locale.path)}: missing plurals '{name}'")
    for name in extra_strings:
        report.error(f"{rel(locale.path)}: string '{name}' does not exist in the base")
    for name in extra_plurals:
        report.error(f"{rel(locale.path)}: plurals '{name}' does not exist in the base")

    check_untranslatable(report, tag, base, locale)

    for name in sorted(set(base.strings) & set(locale.strings)):
        base_text = base.strings[name]
        translated = locale.strings[name]
        where = f"{rel(locale.path)}: '{name}'"
        if base_text.strip() and not translated.strip():
            report.error(f"{where}: empty translation")
            continue
        if (
            name not in base.untranslatable
            and name not in base.unformatted
            and name not in locale.unformatted
        ):
            validate_placeholders(
                report,
                where,
                base_text,
                translated,
                base.raw.get(name),
                locale.raw.get(name),
            )

    for name in sorted(set(base.plurals) & set(locale.plurals)):
        base_plural = base.plurals[name]
        translated_plural = locale.plurals[name]
        where = f"{rel(locale.path)}: plurals '{name}'"
        if "other" not in translated_plural.items:
            report.error(f"{where}: missing required quantity 'other'")
        if "other" not in base_plural.items:
            report.error(f"{rel(base.path)}: plurals '{name}' is missing 'other'")
        base_items = set(base_plural.items)
        for quantity in sorted(base_items - set(translated_plural.items)):
            if quantity == "one" and "other" in translated_plural.items:
                # Languages such as Japanese and Chinese legitimately only use other.
                continue
            report.warning(f"{where}: quantity '{quantity}' is not translated")
        for quantity, text in sorted(translated_plural.items.items()):
            if text.strip() == "":
                report.error(f"{where}: quantity '{quantity}' is empty")
                continue
            if quantity in base_plural.items:
                base_text = base_plural.items[quantity]
            else:
                base_text = base_plural.items.get("other", "")
            if base_text and name not in base.unformatted and name not in locale.unformatted:
                validate_placeholders(
                    report,
                    f"{where} ({quantity})",
                    base_text,
                    text,
                    base.raw_plurals.get(name, {}).get(quantity),
                    locale.raw_plurals.get(name, {}).get(quantity),
                )


def load_languages(report: Report) -> list[Language] | None:
    data = read_json(LANGUAGES_FILE, report)
    if not isinstance(data, dict):
        if data is not None:
            report.error(f"{rel(LANGUAGES_FILE)}: expected a JSON object")
        return None
    languages_data = data.get("languages")
    if not isinstance(languages_data, list) or not languages_data:
        report.error(f"{rel(LANGUAGES_FILE)}: 'languages' must be a non-empty list")
        return None

    languages: list[Language] = []
    seen: set[str] = set()
    for index, entry in enumerate(languages_data):
        where = f"{rel(LANGUAGES_FILE)}: languages[{index}]"
        if not isinstance(entry, dict):
            report.error(f"{where}: expected an object")
            continue
        tag = entry.get("tag")
        if not isinstance(tag, str) or not BCP47_RE.match(tag):
            report.error(f"{where}: invalid language tag {tag!r}")
            continue
        if tag in seen:
            report.error(f"{where}: duplicate language tag '{tag}'")
            continue
        seen.add(tag)
        qualifier = entry.get("resourceQualifier")
        if qualifier is not None and not isinstance(qualifier, str):
            report.error(f"{where}: resourceQualifier must be a string or null")
            qualifier = None
        quality = entry.get("quality")
        if quality not in VALID_QUALITIES:
            report.error(f"{where}: quality must be one of {sorted(VALID_QUALITIES)}")
            quality = "machine"
        native_name = entry.get("nativeName")
        if not isinstance(native_name, str) or not native_name.strip():
            report.error(f"{where}: nativeName is required")
            native_name = tag
        reviewers = entry.get("reviewers", [])
        if not isinstance(reviewers, list) or not all(
            isinstance(item, str) and item.strip() for item in reviewers
        ):
            report.error(f"{where}: reviewers must be a list of non-empty strings")
            reviewers = []
        if quality == "human" and not reviewers and not entry.get("isSource"):
            report.error(
                f"{where}: human translations require at least one reviewer"
            )
        is_source = bool(entry.get("isSource"))
        languages.append(
            Language(
                tag=tag,
                qualifier=qualifier,
                native_name=native_name,
                quality=quality,
                is_source=is_source,
                reviewers=reviewers,
            )
        )

    sources = [language for language in languages if language.is_source]
    if len(sources) != 1:
        report.error(
            f"{rel(LANGUAGES_FILE)}: exactly one language must set isSource=true "
            f"(found {len(sources)})"
        )
    for language in sources:
        if language.quality != "human":
            report.error(
                f"{rel(LANGUAGES_FILE)}: source language '{language.tag}' must be human"
            )
    return languages


def expected_qualifier(tag: str) -> str | None:
    if tag == "en":
        return None
    parts = tag.split("-")
    if len(parts) == 2 and len(parts[1]) == 2 and parts[1].isalpha():
        return f"{parts[0]}-r{parts[1].upper()}"
    return tag


def check_metadata(report: Report, languages: list[Language]) -> None:
    declared_tags = {language.tag for language in languages}
    config_tags: set[str] = set()
    try:
        config_root = ET.parse(LOCALES_CONFIG).getroot()
        for element in config_root:
            if local_name(element.tag) == "locale":
                name = element.get("name") or next(
                    (
                        value
                        for key, value in element.attrib.items()
                        if local_name(key) == "name"
                    ),
                    None,
                )
                if name:
                    config_tags.add(name)
    except FileNotFoundError:
        report.error(f"{rel(LOCALES_CONFIG)}: file not found")
    except ET.ParseError as exc:
        report.error(f"{rel(LOCALES_CONFIG)}: invalid XML ({exc})")

    for tag in sorted(declared_tags - config_tags):
        report.error(f"{rel(LOCALES_CONFIG)}: missing locale '{tag}'")
    for tag in sorted(config_tags - declared_tags):
        report.error(
            f"{rel(LOCALES_CONFIG)}: locale '{tag}' is not declared in languages.json"
        )

    declared_dirs: set[str] = set()
    for language in languages:
        expected = expected_qualifier(language.tag)
        if language.qualifier != expected:
            report.error(
                f"{rel(LANGUAGES_FILE)}: language '{language.tag}' should use "
                f"resourceQualifier {expected!r}, found {language.qualifier!r}"
            )
        if language.qualifier is None:
            path = RES_DIR / "values" / "strings.xml"
            declared_dirs.add("values")
        else:
            path = RES_DIR / f"values-{language.qualifier}" / "strings.xml"
            declared_dirs.add(f"values-{language.qualifier}")
        if not path.exists():
            report.error(
                f"{rel(LANGUAGES_FILE)}: resource file for '{language.tag}' "
                f"does not exist ({rel(path)})"
            )

    for directory in sorted(RES_DIR.iterdir()):
        if not directory.is_dir() or not directory.name.startswith("values"):
            continue
        if not (directory / "strings.xml").exists():
            continue
        if directory.name not in declared_dirs:
            report.error(
                f"{rel(directory)}: locale directory is not declared in languages.json"
            )


def check_update_json(report: Report, languages: list[Language]) -> None:
    data = read_json(UPDATE_JSON, report)
    if not isinstance(data, dict):
        if data is not None:
            report.error(f"{rel(UPDATE_JSON)}: expected a JSON object")
        return
    content = data.get("updateContent")
    if isinstance(content, str):
        report.warning(
            f"{rel(UPDATE_JSON)}: legacy single-language updateContent; "
            "use an object keyed by language tag"
        )
        return
    if not isinstance(content, dict):
        report.error(f"{rel(UPDATE_JSON)}: updateContent must be an object or string")
        return
    if not content.get("en"):
        report.error(f"{rel(UPDATE_JSON)}: updateContent must provide an 'en' fallback")
    declared_tags = {language.tag for language in languages}
    for key, value in content.items():
        if not isinstance(key, str) or not BCP47_RE.match(key):
            report.error(f"{rel(UPDATE_JSON)}: invalid updateContent key {key!r}")
        if not isinstance(value, str) or not value.strip():
            report.error(f"{rel(UPDATE_JSON)}: updateContent['{key}'] must be non-empty")
    for tag in sorted(declared_tags - set(content)):
        report.warning(
            f"{rel(UPDATE_JSON)}: updateContent has no '{tag}' body; "
            "the app will fall back to English"
        )


def check_legacy_brand(report: Report, resource: ResourceFile) -> None:
    for name, text in sorted(resource.strings.items()):
        if any(brand in text for brand in LEGACY_BRANDS):
            report.warning(
                f"{rel(resource.path)}: '{name}' uses the legacy brand KigHelper; "
                "use the localized app name instead"
            )
    for name, plural in sorted(resource.plurals.items()):
        for quantity, text in sorted(plural.items.items()):
            if any(brand in text for brand in LEGACY_BRANDS):
                report.warning(
                    f"{rel(resource.path)}: plurals '{name}' ({quantity}) uses the "
                    "legacy brand KigHelper; use the localized app name instead"
                )


def check_base_english(report: Report, base: ResourceFile) -> None:
    for name, text in sorted(base.strings.items()):
        if CJK_RE.search(text):
            report.warning(
                f"{rel(base.path)}: '{name}' contains CJK characters in the English base"
            )
    for name, plural in sorted(base.plurals.items()):
        for quantity, text in sorted(plural.items.items()):
            if CJK_RE.search(text):
                report.warning(
                    f"{rel(base.path)}: plurals '{name}' ({quantity}) contains "
                    "CJK characters in the English base"
                )


def status_rows(
    languages: Iterable[Language], resources: dict[str, ResourceFile], base: ResourceFile
) -> list[dict[str, object]]:
    rows: list[dict[str, object]] = []
    base_strings = len(base.strings)
    base_plurals = len(base.plurals)
    for language in languages:
        resource = resources.get(language.tag)
        if resource is None:
            continue
        translated_strings = len(set(base.strings) & set(resource.strings))
        translated_plurals = len(set(base.plurals) & set(resource.plurals))
        total = base_strings + base_plurals
        translated = translated_strings + translated_plurals
        rows.append(
            {
                "tag": language.tag,
                "native": language.native_name,
                "quality": language.quality,
                "strings": f"{translated_strings}/{base_strings}",
                "plurals": f"{translated_plurals}/{base_plurals}",
                "percent": (translated / total * 100) if total else 0.0,
                "reviewers": ", ".join(language.reviewers) or "—",
            }
        )
    return rows


def print_status(rows: list[dict[str, object]]) -> None:
    print("Language  Quality  Strings     Plurals   Complete  Reviewers")
    print("--------  -------  ----------  --------  --------  ---------")
    for row in rows:
        print(
            f"{row['tag']:<8}  {row['quality']:<7}  {row['strings']:<10}  "
            f"{row['plurals']:<8}  {row['percent']:>7.1f}%  {row['reviewers']}"
        )


def write_status(path: Path, rows: list[dict[str, object]]) -> None:
    lines = [
        "# Translation status",
        "",
        "> Generated by the i18n checker. Run "
        "`python tools/check_i18n.py --write-status docs/i18n/STATUS.md`",
        "> or `java tools/CheckI18n.java --write-status docs/i18n/STATUS.md`.",
        "> Do not edit by hand; update the resources and rerun the command.",
        "",
        "| Language | Native name | Quality | Strings | Plurals | Complete | Reviewers |",
        "|---|---|---|---|---|---|---|",
    ]
    for row in rows:
        lines.append(
            f"| `{row['tag']}` | {row['native']} | {row['quality']} | "
            f"{row['strings']} | {row['plurals']} | {row['percent']:.1f}% | "
            f"{row['reviewers']} |"
        )
    lines.extend(
        [
            "",
            "`machine` means the text was produced by a machine or AI and has not "
            "been reviewed by a native speaker. See [CONTRIBUTING.md](CONTRIBUTING.md) "
            "for the review process.",
            "",
        ]
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines), encoding="utf-8", newline="\n")
    print(f"Wrote {rel(path)}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--strict", action="store_true", help="treat warnings as errors"
    )
    parser.add_argument(
        "--status", action="store_true", help="print translation coverage"
    )
    parser.add_argument(
        "--write-status",
        metavar="PATH",
        type=Path,
        help="write a Markdown status table to PATH",
    )
    args = parser.parse_args()

    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    report = Report()
    languages = load_languages(report)
    if languages is None:
        report.print()
        return 1

    base_path = RES_DIR / "values" / "strings.xml"
    base = parse_resources(base_path, report)
    if base is None:
        report.print()
        return 1
    check_base_english(report, base)
    check_legacy_brand(report, base)

    resources: dict[str, ResourceFile] = {"en": base}
    for language in languages:
        if language.tag == "en":
            continue
        if language.qualifier is None:
            continue
        path = RES_DIR / f"values-{language.qualifier}" / "strings.xml"
        resource = parse_resources(path, report)
        if resource is None:
            continue
        resources[language.tag] = resource
        check_legacy_brand(report, resource)
        check_locale(report, language.tag, base, resource)

    check_metadata(report, languages)
    check_update_json(report, languages)

    rows = status_rows(languages, resources, base)
    if args.status or args.write_status:
        print_status(rows)
        print()
    if args.write_status:
        write_status(args.write_status, rows)

    report.print()
    if report.errors or (args.strict and report.warnings):
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
