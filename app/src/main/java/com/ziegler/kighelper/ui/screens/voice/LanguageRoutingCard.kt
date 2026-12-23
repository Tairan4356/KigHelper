package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.LanguageVoiceBinding
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import com.ziegler.kighelper.utils.voice.canonicalLanguageBucket

/**
 * 多语言端侧模型路由卡片：置于选择模型对话框内。
 * - 提供自动路由开关（默认开启）；
 * - 仅列出当前已安装可用模型支持的语言选项；
 * - 遇到不支持的语言时在推理路由阶段自动回退系统 TTS。
 */
@Composable
fun LanguageRoutingCard(
    autoRoutingEnabled: Boolean,
    overrides: Map<String, LanguageVoiceBinding>,
    installedModels: List<OfflineVoiceModelStatus>,
    appLocaleTag: String,
    onAutoRoutingEnabledChange: (Boolean) -> Unit,
    onSelectBinding: (languageCode: String, binding: LanguageVoiceBinding?) -> Unit
) {
    var editingLanguageCode by remember { mutableStateOf<String?>(null) }
    val appLangBucket = remember(appLocaleTag) { canonicalLanguageBucket(appLocaleTag) }
    val readyModels = remember(installedModels) {
        installedModels.filter { it.isReady && it.isRuntimeCompatible }
    }
    val supportedLanguageBuckets = remember(readyModels, appLangBucket) {
        val buckets = linkedSetOf<String>()
        readyModels.forEach { status ->
            status.supportedLanguages.mapNotNull { canonicalLanguageBucket(it) }
                .forEach { buckets.add(it) }
        }
        val preferredOrder = listOfNotNull(appLangBucket, "zh", "en", "ja").distinct()
        buckets.sortedWith(compareBy({ bucket ->
            preferredOrder.indexOf(bucket).let { if (it == -1) Int.MAX_VALUE else it }
        }, { it }))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.voice_language_routing_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.voice_language_routing_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = autoRoutingEnabled, onCheckedChange = onAutoRoutingEnabledChange
                )
            }
            AnimatedVisibility(visible = autoRoutingEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider()
                    if (supportedLanguageBuckets.isEmpty()) {
                        Text(
                            text = stringResource(R.string.voice_language_routing_no_languages),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        supportedLanguageBuckets.forEach { langCode ->
                            val langLabel = formatLanguageBucketLabel(langCode, appLocaleTag)
                            val binding = overrides[langCode]
                            val boundModel = binding?.let { b ->
                                readyModels.firstOrNull {
                                    it.pack.id == b.modelId && it.supportsLanguage(langCode)
                                }
                            }
                            val bindingLabel = boundModel?.primaryDisplayName(appLocaleTag)
                                ?: stringResource(R.string.voice_language_routing_auto)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingLanguageCode = langCode }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = langLabel, style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = bindingLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (boundModel != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingLanguageCode?.let { langCode ->
        val langLabel = formatLanguageBucketLabel(langCode, appLocaleTag)
        val currentBinding = overrides[langCode]
        val matchingCandidates = remember(readyModels, langCode) {
            readyModels.filter { it.supportsLanguage(langCode) }
        }
        val activeBindingId = currentBinding?.modelId?.takeIf { id ->
            matchingCandidates.any { it.pack.id == id }
        }
        AlertDialog(onDismissRequest = { editingLanguageCode = null }, title = {
            Text(
                stringResource(
                    R.string.voice_language_routing_pick_title, langLabel
                )
            )
        }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(langCode, null)
                            editingLanguageCode = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = activeBindingId == null, onClick = {
                                onSelectBinding(langCode, null)
                                editingLanguageCode = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.voice_language_routing_auto))
                    }
                }
                items(matchingCandidates, key = { it.pack.id }) { status ->
                    val isSelected = activeBindingId == status.pack.id
                    val badges = formatLanguageBadges(status.supportedLanguages, appLocaleTag)
                    Row(modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectBinding(
                                langCode, LanguageVoiceBinding(status.pack.id, 0)
                            )
                            editingLanguageCode = null
                        }
                        .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = isSelected, onClick = {
                                onSelectBinding(
                                    langCode, LanguageVoiceBinding(status.pack.id, 0)
                                )
                                editingLanguageCode = null
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                status.primaryDisplayName(appLocaleTag),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (badges.isNotEmpty()) {
                                Text(
                                    text = badges,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = { editingLanguageCode = null }) {
                Text(stringResource(R.string.common_close))
            }
        })
    }
}
