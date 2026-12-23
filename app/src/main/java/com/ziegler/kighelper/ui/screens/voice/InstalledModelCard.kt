package com.ziegler.kighelper.ui.screens.voice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.asString
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus

internal data class ModelStorageBreakdown(
    val modelBytes: Long, val cacheBytes: Long
) {
    val totalBytes: Long get() = modelBytes + cacheBytes
}

@Composable
internal fun InstalledModelCard(
    status: OfflineVoiceModelStatus,
    appLocaleTag: String,
    selected: Boolean,
    needsEspeak: Boolean,
    storage: ModelStorageBreakdown?,
    isGeneratingPreview: Boolean,
    onCardClick: () -> Unit,
    onEditAliasClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val compatibilityIssue = status.runtimeCompatibilityIssue
    val canSelect = !needsEspeak && status.isReady && compatibilityIssue == null
    val primaryName = status.primaryDisplayName(appLocaleTag)
    val originalName = status.originalDisplayName(appLocaleTag)
    val languageBadges = formatLanguageBadges(status.supportedLanguages, appLocaleTag)
    val metaParts = buildList {
        if (languageBadges.isNotEmpty()) {
            add(languageBadges)
        }
        if (status.pack.speakerCount > 1) {
            add(stringResource(R.string.voice_model_speakers_count, status.pack.speakerCount))
        }
    }

    Card(
        onClick = onCardClick,
        enabled = canSelect,
        modifier = Modifier.fillMaxWidth(),
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 8.dp, bottom = 8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected) {
                            if (isGeneratingPreview) CircularProgressIndicator(
                                modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                            )
                            else Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.voice_model_selected),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = primaryName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (status.hasAlias) {
                        Text(
                            text = originalName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditAliasClick) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.voice_model_alias_edit)
                        )
                    }
                    IconButton(onClick = onDeleteClick) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.voice_model_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (metaParts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (storage != null) {
                        Text(
                            text = formatStorageSize(storage.totalBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val warningText = when {
                needsEspeak -> stringResource(R.string.voice_model_needs_engine)
                compatibilityIssue != null -> compatibilityIssue.asString()
                status.isPartiallyInstalled -> stringResource(
                    R.string.voice_model_missing, status.missingFiles.joinToString()
                )

                !status.isReady -> stringResource(R.string.voice_model_incomplete)
                else -> null
            }
            if (warningText != null) {
                Text(
                    text = warningText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
internal fun EditModelAliasDialog(
    originalName: String, currentAlias: String, onDismiss: () -> Unit, onSave: (String?) -> Unit
) {
    var aliasInput by remember(currentAlias) { mutableStateOf(currentAlias) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_model_alias_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveOutlinedTextField(
                    value = aliasInput,
                    onValueChange = { aliasInput = it },
                    label = { Text(originalName) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(aliasInput.trim().takeIf { it.isNotEmpty() }) }) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        })
}
