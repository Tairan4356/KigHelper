# Localization test matrix

Use this matrix for translation pull requests and release candidates. Record the build, device,
system language, app language, and result for each row.

## 1. Automated gates

Run from the repository root:

```bash
python tools/check_i18n.py --strict    # Python reference implementation
java tools/CheckI18n.java --strict     # JDK implementation
./gradlew :app:assembleStableDebug
./gradlew :app:testStableDebugUnitTest
./gradlew :app:lintStableDebug
```

| Gate                              | Expected                                                                    |
|-----------------------------------|-----------------------------------------------------------------------------|
| Python or Java checker `--strict` | 0 errors, 0 warnings, all locales 100% key coverage                         |
| Resource build                    | `values*` resources compile; no missing placeholder errors                  |
| Unit tests                        | TTS language resolution, punctuation normalization, and existing tests pass |
| Lint                              | 0 errors; warnings reviewed                                                 |
| AAB/manifest                      | `bundle.language.enableSplit = false`; `android:localeConfig` present       |

## 2. Device and OS matrix

Test at least one device per row. API 28 is the minimum supported version; API 33+ exercises
`LocaleManager`; API 37 is the target SDK.

| Android version | Device type       | System language     | Purpose                                       |
|-----------------|-------------------|---------------------|-----------------------------------------------|
| 9 (API 28)      | phone             | English             | Legacy `attachBaseContext` language switch    |
| 13 (API 33)     | phone             | Simplified Chinese  | Per-app language via `LocaleManager`          |
| 14 (API 34)     | phone             | Japanese            | Partial photo access strings, predictive back |
| 15+ (API 35+)   | phone             | Traditional Chinese | Current target behavior, dynamic islands      |
| 13+             | tablet / foldable | English             | Large-screen layout and side navigation       |

For each device, switch the app language through:

1. The welcome page (preview only, then Next/Skip).
2. Settings → Language (immediate rebuild).
3. System settings → Apps → KiguSay → Language (API 33+).

Verify the app rebuilds once, keeps the selected language after restart, and does not change the
system language.

## 3. Locale matrix

Repeat the smoke test for every supported language and one unsupported system language. Unsupported
languages must fall back to English.

| Locale                         | Language picker label   | Quality badge | Date sample   | Fallback check            |
|--------------------------------|-------------------------|---------------|---------------|---------------------------|
| `en`                           | English + `EN`          | machine       | `Dec 1, 2026` | base                      |
| `zh-CN`                        | 简体中文 + 🇨🇳             | human         | `2026年12月1日`  | n/a                       |
| `zh-TW`                        | 繁體中文 + 🇹🇼             | machine       | `2026年12月1日`  | n/a                       |
| `ja`                           | 日本語 + 🇯🇵              | machine       | `2026年12月1日`  | n/a                       |
| Unsupported (for example `fr`) | Follow system / English | machine       | English       | app falls back to English |

## 4. Screen smoke matrix

For each locale, open every screen and check for missing keys, mixed language, truncation, and
placeholder errors.

| Area                   | What to check                                                            |
|------------------------|--------------------------------------------------------------------------|
| Welcome / onboarding   | Language preview, app name, Next/Skip persistence, default data language |
| Onboarding permissions | Notification, overlay, lock screen, dynamic island hints                 |
| Settings               | Every section, language picker, TTS language, dialogs, font manager      |
| Navigation             | Bottom/side labels, reorder dialog, custom home page                     |
| Main / phrases         | Empty state, phrase cards, group menus, add/edit dialog                  |
| Input                  | Hint, clear, speak                                                       |
| Phrase editor          | Text/image/video tabs, media import hints, color picker                  |
| Phrase import/export   | File name, merge/replace, success/failure, share sheet                   |
| Social card            | Editor fields, platforms, templates, QR capacity, share sheet            |
| Camera                 | Modes, permission card, lens labels, scan result, gallery picker         |
| Timeline               | Filters, empty state, partial access, selection, delete dialogs, dates   |
| Voice                  | Engine tabs, model picker, compliance notice, network API, presets       |
| Global voice settings  | Parameters, pre-generation, cache clear, TTS fallback                    |
| Notifications          | Channel name/description, running state, replay action                   |
| Widgets                | Placeholder, avatar/QR descriptions, platform fallback                   |
| About / update         | Version, licenses, update dialog, multilingual update body               |

## 5. Layout matrix

Run the screen smoke test at these configurations, focusing on long German-like strings and
Japanese/Chinese line breaking:

| Width / scale | Configurations                               |
|---------------|----------------------------------------------|
| 320dp         | Phone portrait, 1.0x and 2.0x font scale     |
| 360–411dp     | Phone portrait, 1.0x, 1.3x, 2.0x             |
| 600dp+        | Tablet portrait and landscape, 1.0x and 1.3x |
| Landscape     | Phone landscape, 1.0x and 1.3x               |

Check:

- Buttons and navigation labels do not ellipsize critical actions.
- Dialog titles and destructive actions stay visible.
- Snackbars wrap instead of clipping.
- The display area still shows the largest possible phrase text.
- No text overlaps the status bar, navigation bar, or camera controls.

## 6. TTS matrix

| App language        | TTS reading language | Expected                                            |
|---------------------|----------------------|-----------------------------------------------------|
| English             | Auto                 | English voice selected from Latin text              |
| English             | Follow app language  | `en` voice                                          |
| Simplified Chinese  | Simplified Chinese   | `zh-CN` voice; missing voice shows a settings hint  |
| Traditional Chinese | Traditional Chinese  | `zh-TW` voice; falls back per resolver when missing |
| Japanese            | Japanese             | `ja` voice                                          |
| Any                 | English              | English voice; punctuation normalized to half-width |
| Any                 | Auto + mixed text    | Kana/CJK detection chooses the expected language    |

Also verify:

- System TTS language changes on the next utterance without restarting.
- On-device models use their own `languageTag`; changing the UI language does not change the model
  language.
- A missing TTS voice shows one clear message and does not crash.
- Punctuation is not duplicated or converted to the wrong width.

## 7. Data-language checks

- Fresh install in each language: default groups, phrases, voice presets, and hint text use that
  language.
- Change the UI language after onboarding: existing user content keeps its original language; UI
  chrome changes immediately.
- Import an old `.kigphrase` file: imported content keeps its stored language.
- Old scan history and old custom models without `languageTag` still open without crashing.

## 8. Release sign-off

| Check                                     | Owner      | Result |
|-------------------------------------------|------------|--------|
| Automated gates pass                      | maintainer | ☐      |
| Device/OS matrix completed                | maintainer | ☐      |
| All four locales smoke-tested             | maintainer | ☐      |
| 320dp + 2.0x layout checked               | maintainer | ☐      |
| TTS matrix checked                        | maintainer | ☐      |
| `update.json` deployed with all languages | maintainer | ☐      |
| Translation quality labels reviewed       | maintainer | ☐      |
