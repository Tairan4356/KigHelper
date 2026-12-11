# i18n checker tools

The repository ships two equivalent implementations of the translation checker. Use whichever
runtime is available on your machine; CI runs both so they stay in sync.

| Checker               | Implementation | Runtime     | Entry point            |
|-----------------------|----------------|-------------|------------------------|
| Reference             | Python         | Python 3.8+ | `tools/check_i18n.py`  |
| Android-friendly port | Java           | JDK 21      | `tools/CheckI18n.java` |

Tests:

| Tests                      | Runtime | Command                                                                                                        |
|----------------------------|---------|----------------------------------------------------------------------------------------------------------------|
| `tools/test_check_i18n.py` | Python  | `python -m unittest discover -s tools -p "test_*.py"`                                                          |
| `tools/TestCheckI18n.java` | JDK     | `javac -d tools/build tools/CheckI18n.java tools/TestCheckI18n.java` then `java -cp tools/build TestCheckI18n` |

## Java workflow

Android Studio already ships a JDK, so no Python installation is needed. Add its `bin` directory to
`PATH`, or use the full path to `java`/`javac`, then run:

```bash
# Validate every resource and metadata file
java tools/CheckI18n.java --strict

# Show translation coverage
java tools/CheckI18n.java --status

# Regenerate docs/i18n/STATUS.md
java tools/CheckI18n.java --write-status docs/i18n/STATUS.md

# Run the checker's own parity tests
javac -encoding UTF-8 -d tools/build tools/CheckI18n.java tools/TestCheckI18n.java
java -cp tools/build TestCheckI18n
```

`CheckI18n.java` is a single-file program: `java tools/CheckI18n.java` compiles and runs it in one
step. It automatically finds the repository root from the current directory, so it also works when
invoked from a subdirectory.

The Java port uses only the JDK: DOM for Android XML and a small built-in JSON parser for
`languages.json` and `update.json`. It does not need Gson, Gradle, or the Android SDK.

## Python workflow

```bash
python tools/check_i18n.py --strict
python tools/check_i18n.py --status
python tools/check_i18n.py --write-status docs/i18n/STATUS.md
python -m unittest discover -s tools -p "test_*.py"
```

## Keeping the ports in sync

- Treat `tools/check_i18n.py` as the reference implementation for behavior and messages.
- When you add or change a validation rule, update both `check_i18n.py` and `CheckI18n.java`, plus
  their tests.
- Both implementations must report `0 error(s), 0 warning(s)` on a clean checkout, and
  `--write-status` must produce the same `STATUS.md`.
- CI runs the Python and Java jobs independently; a parity failure blocks the workflow.

## What is checked

- XML well-formedness, duplicate resource names.
- Missing/extra strings and plurals compared with the English base.
- Placeholder index, type, count, and HTML tag consistency.
- `<plurals>` names, quantities, and the required `other` item.
- `translatable="false"` and `formatted="false"`.
- `languages.json`, `locales_config.xml`, and `values-*` directory consistency.
- `update.json` language coverage and legacy single-string format.
- Legacy `KigHelper` branding in user-visible strings.
