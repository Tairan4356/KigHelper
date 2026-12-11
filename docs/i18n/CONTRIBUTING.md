# Translation Guide / 翻译指南

KiguSay welcomes translation contributions. English is the base language and Simplified Chinese is
the original source language. Every user-visible string lives in
`app/src/main/res/values*/strings.xml`.

## Before you start

- Read [GLOSSARY.md](GLOSSARY.md) and keep product terminology consistent.
- Check [STATUS.md](STATUS.md) for current coverage and review status.
- For a new language, open an issue first so the locale can be added to `languages.json` and
  `locales_config.xml` consistently.

## Add or update a language

1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<qualifier>/strings.xml`.
    - Simplified Chinese: `values-zh-rCN`
    - Traditional Chinese: `values-zh-rTW`
    - Japanese: `values-ja`
    - A new language: use the Android resource qualifier, for example `values-ko` or
      `values-pt-rBR`.
2. Translate only the text content. Keep `name`, `translatable`, `formatted`, and format
   placeholders unchanged.
3. Add or update the language entry in `app/src/main/assets/i18n/languages.json`.
4. Add the locale to `app/src/main/res/xml/locales_config.xml`; the tag must match `languages.json`.
5. Run the checker (`python tools/check_i18n.py --strict` or
   `java tools/CheckI18n.java --strict`) and fix every error.
6. Submit a pull request using the translation PR template with the language, translation method,
   and reviewer information.

## Checks

Use either implementation; they perform the same validation. See
[`tools/README.md`](../../tools/README.md) for details.

Java:

```bash
java tools/CheckI18n.java --strict
java tools/CheckI18n.java --status
java tools/CheckI18n.java --write-status docs/i18n/STATUS.md
javac -encoding UTF-8 -d tools/build tools/CheckI18n.java tools/TestCheckI18n.java
java -cp tools/build TestCheckI18n
```

Python:

```bash
python tools/check_i18n.py            # validate resources and metadata
python tools/check_i18n.py --strict   # warnings also fail (used by CI)
python tools/check_i18n.py --status   # translation coverage table
python tools/check_i18n.py --write-status docs/i18n/STATUS.md
python -m unittest discover -s tools -p "test_*.py" -v  # checker tests
```

The checker validates:

- XML well-formedness and duplicate resource names.
- Missing or extra string/plural keys compared with the base language.
- Placeholder indexes, types, counts, and HTML tags.
- `<plurals>` names, quantities, and the required `other` item.
- `translatable="false"` entries.
- `languages.json`, `locales_config.xml`, and `values-*` directories.
- `update.json` language coverage.
- Legacy `KigHelper` branding in user-visible strings.

Run the Android build after resource changes:

```bash
./gradlew :app:assembleStableDebug :app:testStableDebugUnitTest
./gradlew :app:lintStableDebug
```

## Translation quality

- `machine`: machine translation, AI draft, or not yet reviewed by a native speaker.
- `human`: reviewed by a native speaker. List the reviewer in `languages.json`.

Do not mark a translation as `human` without an actual review. AI proofreading
does not count as a human review.

A review should cover:

- Meaning and tone in context, not just word-by-word accuracy.
- Product terminology from the glossary.
- Placeholders and plural forms.
- UI length: buttons, navigation labels, dialogs, and snackbars should not overflow at 320dp width
  or 2.0x font scale.
- Punctuation and spacing conventions for the target language.
- No mixed-language leftovers (for example English text in a Japanese screen).

## Rules

- Keep placeholders such as `%1$s` and `%2$d` in the same order and with the same type.
- Do not translate URLs, package names, model IDs, or technical keys.
- Use `<plurals>` for count-dependent text.
- Preserve line breaks (`\n`) and leading/trailing spaces where they are intentional.
- Keep the app name localized according to the existing `app_name` value unless the maintainer
  requests otherwise.
- Do not add comments inside translated strings. Put translator notes in the pull request instead.
- When an English source string changes, update all locales in the same pull request. Do not leave a
  key with stale meaning.

## Release and status

`STATUS.md` is generated from the resources and metadata. Do not edit it by hand. Maintainers update
it after merging translation changes:

```bash
python tools/check_i18n.py --write-status docs/i18n/STATUS.md
```

Machine-translated languages show a robot badge in the language picker. The badge is removed only
after a native-speaker review and a `human` quality entry in `languages.json`.
