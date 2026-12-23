package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.utils.voice.RemoteVoiceModelCatalogEntry

/**
 * 在线安装列表单项：显示模型名称、语言、说话者数量与体积（含开源协议）。
 */
@Composable
internal fun OnlineCatalogModelItem(
    entry: RemoteVoiceModelCatalogEntry,
    appLocaleTag: String,
    installed: Boolean,
    partiallyInstalled: Boolean,
    isInstalling: Boolean,
    needsEspeak: Boolean,
    onInstall: () -> Unit
) {
    val languageBadges = formatLanguageBadges(entry.pack.supportedLanguages, appLocaleTag)
    val displayName = entry.pack.displayNameFor(appLocaleTag)
    val displayDescription =
        entry.pack.descriptionFor(appLocaleTag) ?: entry.pack.descriptionRes?.let {
            stringResource(it)
        } ?: entry.pack.description

    val metaParts = buildList {
        if (languageBadges.isNotEmpty()) {
            add(languageBadges)
        }
        add(stringResource(R.string.voice_model_speakers_count, entry.pack.speakerCount))
        entry.sizeBytes?.takeIf { it > 0L }?.let { add(formatStorageSize(it)) }
        if (entry.licenseName.isNotBlank()) {
            add(entry.licenseName)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    if (displayDescription.isNotBlank()) {
                        Text(
                            text = displayDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = onInstall, enabled = !isInstalling && !installed && !needsEspeak
                ) {
                    Text(
                        when {
                            needsEspeak -> stringResource(R.string.voice_model_needs_engine_short)
                            installed -> stringResource(R.string.voice_model_installed_badge)
                            partiallyInstalled -> stringResource(R.string.voice_model_fill_files)
                            else -> stringResource(R.string.voice_model_install)
                        }
                    )
                }
            }
            Text(
                text = when {
                    needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                    partiallyInstalled -> stringResource(
                        R.string.voice_model_partial_after_import,
                        entry.pack.requiredFiles.filterNot { it == "config.json" }.joinToString()
                    )

                    else -> metaParts.joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
