# Localized release checklist

Use this checklist for every release that changes user-visible strings or adds a language. It complements the general release process; it does not replace device smoke testing.

## 1. Freeze translations

- [ ] All string changes are merged; no translation PR is left open.
- [ ] `app/src/main/res/values/strings.xml` is the complete English base.
- [ ] `values-zh-rCN`, `values-zh-rTW`, and `values-ja` have the same keys.
- [ ] New plural resources include `other`; language-specific quantities are
      correct.
- [ ] `translatable="false"` is used only for technical constants.
- [ ] `languages.json` quality is accurate. Do not mark a language `human`
      without a native-speaker reviewer.
- [ ] `docs/i18n/STATUS.md` is regenerated and committed.

## 2. Automated validation

```bash
# Use either checker; both implementations run in CI.
python tools/check_i18n.py --strict
java tools/CheckI18n.java --strict

./gradlew :app:assembleStableDebug
./gradlew :app:testStableDebugUnitTest
./gradlew :app:lintStableDebug
```

- [ ] Checker reports 0 errors and 0 warnings.
- [ ] Debug build succeeds.
- [ ] Unit tests pass.
- [ ] Lint has 0 errors; new warnings are reviewed.
- [ ] No user-visible string was added outside `strings.xml` (check Kotlin
      literals in the changed files).

## 3. Version and remote update metadata

- [ ] `versionCode` and `versionName` are bumped in `app/build.gradle.kts`.
- [ ] `update.json` keeps the original single-string structure (Simplified
      Chinese) for pre-i18n app versions and the `zh-CN` app language.
- [ ] `update/en.json`, `update/zh-TW.json`, and `update/ja.json` exist and
      share `update.json`'s `versionCode`, `versionName`, and `downloadUrl`.
- [ ] `update/` has no `zh-CN.json`, and there are no legacy `update-<tag>.json`
      files at the repository root.
- [ ] Release notes are accurate in all four languages, especially product
      names and version numbers.

## 4. Bundle and manifest checks

- [ ] `bundle { language { enableSplit = false } }` is still present.
- [ ] `android:localeConfig="@xml/locales_config"` is present in the manifest.
- [ ] `locales_config.xml` lists every language in `languages.json`.
- [ ] `assets/i18n/languages.json` is packaged in the APK/AAB.
- [ ] Build the release bundle and confirm all four `values-*` resource sets
      are included (for example with `bundletool dump resources` or by
      inspecting the APK).
- [ ] Verify the release is signed with the expected key.

## 5. Device smoke test

Follow [TEST_MATRIX.md](TEST_MATRIX.md). At minimum:

- [ ] Fresh install follows the system language; unsupported system languages
      fall back to English.
- [ ] Welcome page preview does not persist until Next/Skip.
- [ ] Settings language switch rebuilds once and persists after restart.
- [ ] Each locale shows no mixed-language screens in the smoke matrix.
- [ ] Dates, plural counts, and TTS language behave correctly.
- [ ] Notifications and widgets use the app language, not only the system
      language.
- [ ] 320dp width and 2.0x font scale do not clip primary actions.
- [ ] Update dialog shows the body for the current app language.

## 6. Publish

- [ ] Tag the release commit.
- [ ] Publish the signed AAB/APK.
- [ ] Publish the matching `update.json` and all `update/*.json` files.
- [ ] Update the GitHub release notes with a short language section.
- [ ] Announce translation changes and invite native-speaker review.
- [ ] After release, open issues for any machine-translated language that still
      needs review.

## 7. Rollback preparation

- [ ] Keep the previous `update.json`, `update/*.json`, and APK/AAB available.
- [ ] If a localization regression is found, revert the resource commit rather
      than editing generated artifacts.
- [ ] Re-run the i18n checker (`python tools/check_i18n.py --strict` or
      `java tools/CheckI18n.java --strict`) after any hotfix.
