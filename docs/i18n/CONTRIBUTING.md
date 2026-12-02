# Translation Guide / 翻译指南

KiguSay welcomes translation contributions. The English resources are the base language, and Simplified Chinese is the original source language.

## Add or update a language

1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<qualifier>/strings.xml`.
   - Simplified Chinese: `values-zh-rCN`
   - Traditional Chinese: `values-zh-rTW`
   - Japanese: `values-ja`
2. Translate only the text content. Keep `name`, `translatable`, `formatted`, and format placeholders unchanged.
3. Add or update the language entry in `app/src/main/assets/i18n/languages.json`.
4. Add the locale to `app/src/main/res/xml/locales_config.xml`.
5. Run `python tools/check_i18n.py` once the checker is added in P4.
6. Submit a pull request with the language, translation method, and reviewer information.

## Translation quality

- `machine`: machine translation, AI draft, or not yet reviewed by a native speaker.
- `human`: reviewed by a native speaker. List the reviewer in `languages.json`.

Do not mark a translation as `human` without an actual review.

## Rules

- Keep placeholders such as `%1$s` and `%2$d` in the same order and with the same type.
- Do not translate URLs, package names, model IDs, or technical keys.
- Use `<plurals>` for count-dependent text.
- Preserve line breaks and leading/trailing spaces where they are intentional.
- Keep the app name localized according to the existing `app_name` value unless the maintainer requests otherwise.

## Glossary

| Term | Meaning |
|---|---|
| Kiger | A person wearing a kigurumi mask/character suit |
| Kigurumi | The masked character performance/costume |
| 扩列 | To exchange contacts / expand one's social circle |
| 集邮 | To take a photo together with a cosplayer or character |
| 头壳 | Kigurumi mask/head shell |
| 后勤 | A handler/assistant accompanying a Kiger |

## Current status

See `docs/i18n/IMPLEMENTATION_PLAN.md` for the rollout plan and current phase status.
