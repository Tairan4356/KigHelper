## Translation pull request

<!-- Use this template for translation-only changes. -->

### Language

- [ ] `en`
- [ ] `zh-CN`
- [ ] `zh-TW`
- [ ] `ja`
- [ ] New language: 
<!-- add tag and resource qualifier -->

### Contribution type

- [ ] New translation
- [ ] Translation correction
- [ ] Native-speaker review
- [ ] Terminology / glossary update

### Scope

<!-- Screens, resource keys, or commits affected. -->

### Translation method

- [ ] Written by a native speaker
- [ ] Reviewed by a native speaker (reviewer: <!-- @handle -->)
- [ ] Machine translation
- [ ] AI-assisted draft
- [ ] Mixed

### Checklist

- [ ] `python tools/check_i18n.py --strict` or `java tools/CheckI18n.java --strict` passes with 0 errors and 0 warnings.
- [ ] Keys match the English base; plural resources include `other`.
- [ ] Placeholders keep the same index, type, and count.
- [ ] `translatable="false"` and technical names are unchanged.
- [ ] `languages.json` quality and reviewer fields are accurate.
- [ ] `locales_config.xml` matches the language tag (new languages only).
- [ ] `STATUS.md` was regenerated with either checker.
- [ ] No mixed-language leftovers or legacy `KigHelper` branding.
- [ ] Checked at 320dp width and 2.0x font scale for truncation.

### Screenshots / notes

<!-- Optional: before/after screenshots or terminology decisions. -->
