package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.ui.SettingsViewModel
import com.ziegler.kighelper.ui.components.LanguagePickerDialog
import com.ziegler.kighelper.ui.components.LanguageSelectionSurface

private const val TRANSLATION_GUIDE_URL =
    "https://github.com/Tairan4356/KigHelper/blob/master/docs/i18n/CONTRIBUTING.md"

/** 应用语言选择、翻译质量说明和翻译贡献入口。 */
@Composable
internal fun SettingsLanguageSection(
    settings: AppSettings,
    viewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var showLanguagePicker by remember { mutableStateOf(false) }

    SettingSection(
        title = stringResource(R.string.settings_language_section),
        icon = Icons.Filled.Language
    ) {
        LanguageSelectionSurface(
            selectedLanguage = settings.appLanguage,
            onClick = { showLanguagePicker = true }
        )
        Spacer(modifier = Modifier.size(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            androidx.compose.material3.TextButton(
                onClick = { runCatching { uriHandler.openUri(TRANSLATION_GUIDE_URL) } }
            ) {
                Text(stringResource(R.string.language_help_translate))
            }
        }
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            selectedTag = settings.appLanguage,
            onSelect = { tag ->
                showLanguagePicker = false
                val normalized = AppLocaleStore.normalizeTag(tag)
                if (normalized != AppLocaleStore.normalizeTag(settings.appLanguage)) {
                    viewModel.updateAppLanguage(normalized)
                    AppLocaleStore.recreateForLanguage(context)
                }
            },
            onDismiss = { showLanguagePicker = false },
            onHelpTranslate = {
                runCatching { uriHandler.openUri(TRANSLATION_GUIDE_URL) }
            }
        )
    }
}
