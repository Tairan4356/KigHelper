package com.ziegler.kighelper.ui.screens.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.PhraseGroup
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField

@Composable
fun PhraseExportDialog(
    groups: List<PhraseGroup>,
    onDismiss: () -> Unit,
    onConfirm: (selectedGroupIds: Set<String>, includeMedia: Boolean, fileName: String) -> Unit
) {
    var includeMedia by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("phrases") }
    val selectedGroupIds = remember { mutableStateOf(groups.map { it.id }.toMutableSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ExpressiveOutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text(stringResource(R.string.export_file_name)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    suffix = { Text(".kigphrase") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    stringResource(R.string.export_include_media),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = includeMedia, onCheckedChange = { includeMedia = it })
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.export_include_media_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    stringResource(R.string.export_select_groups),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.export_select_groups_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))

                groups.forEach { group ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedGroupIds.value =
                                    selectedGroupIds.value.toMutableSet().also {
                                        if (group.id in it) it.remove(group.id) else it.add(group.id)
                                    }
                            }
                            .padding(vertical = 2.dp)) {
                        Checkbox(
                            checked = group.id in selectedGroupIds.value,
                            onCheckedChange = { checked ->
                                selectedGroupIds.value =
                                    selectedGroupIds.value.toMutableSet().also {
                                        if (checked) it.add(group.id) else it.remove(group.id)
                                    }
                            })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(group.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        selectedGroupIds.value.toSet(),
                        includeMedia,
                        fileName.ifBlank { "phrases" })
                }) {
                Text(stringResource(R.string.export_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        })
}
