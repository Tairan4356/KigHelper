package com.ziegler.kighelper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.ui.theme.PresetColorNameRes
import com.ziegler.kighelper.ui.theme.PresetColors

@Composable
fun PresetColorGrid(
    selectedIndex: Int,
    onColorSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showNames: Boolean = true
) {
    Column(
        modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (rowIndex in 0..1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (colIndex in 0..3) {
                    val index = rowIndex * 4 + colIndex
                    if (index < PresetColors.size) {
                        PresetColorItem(
                            color = PresetColors[index],
                            name = stringResource(PresetColorNameRes[index]),
                            selected = selectedIndex == index,
                            onClick = { onColorSelected(index) },
                            modifier = Modifier.weight(1f),
                            showName = showNames
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PresetColorItem(
    color: Color,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showName: Boolean = true
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.selectable(
            selected = selected, role = Role.RadioButton, onClick = onClick
        )
    ) {
        val checkTint = if (color.luminance() > 0.5f) Color(0xFF1C1B1F) else Color.White
        Box(
            modifier = Modifier
                .size(48.dp)
                .then(
                    if (selected) {
                        Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    } else {
                        Modifier
                    }
                ), contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = checkTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        if (showName) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CustomColorSelector(
    customColor: Long, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier, verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(customColor.toInt()))
                .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Button(onClick = onClick) {
            Text(stringResource(R.string.settings_color_choose))
        }
    }
}

@Composable
fun ColorPickerDialog(
    initialColor: Long, onColorSelected: (Long) -> Unit, onDismiss: () -> Unit
) {
    var selectedColor by remember { mutableStateOf(initialColor) }
    val red = ((selectedColor shr 16) and 0xFF).toInt()
    val green = ((selectedColor shr 8) and 0xFF).toInt()
    val blue = (selectedColor and 0xFF).toInt()
    var hexInput by remember {
        mutableStateOf(
            String.format(
                "%06X", initialColor.toInt() and 0xFFFFFF
            )
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_color_choose)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(Color(selectedColor.toInt()))
                        .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("#", style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.width(4.dp))
                    ExpressiveOutlinedTextField(
                        value = hexInput,
                        onValueChange = { input ->
                            hexInput = input
                            if (input.length == 6) {
                                selectedColor = input.toLong(16) or 0xFF000000
                            }
                        },
                        inputTransformation = remember {
                            InputTransformation {
                                val current = asCharSequence().toString()
                                val filtered = current.filter {
                                    it.isDigit() || it.lowercaseChar() in 'a'..'f'
                                }
                                if (filtered.length > 6) {
                                    revertAllChanges()
                                } else if (filtered != current) {
                                    replace(0, length, filtered)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))

                ColorChannelSlider(
                    label = "R",
                    description = stringResource(R.string.settings_color_channel_red),
                    value = red,
                    color = Color.Red,
                    onValueChange = { newRed ->
                        selectedColor =
                            0xFF000000 or (newRed.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong()
                        hexInput = String.format("%06X", selectedColor.toInt() and 0xFFFFFF)
                    })
                ColorChannelSlider(
                    label = "G",
                    description = stringResource(R.string.settings_color_channel_green),
                    value = green,
                    color = Color.Green,
                    onValueChange = { newGreen ->
                        selectedColor =
                            0xFF000000 or (red.toLong() shl 16) or (newGreen.toLong() shl 8) or blue.toLong()
                        hexInput = String.format("%06X", selectedColor.toInt() and 0xFFFFFF)
                    })
                ColorChannelSlider(
                    label = "B",
                    description = stringResource(R.string.settings_color_channel_blue),
                    value = blue,
                    color = Color.Blue,
                    onValueChange = { newBlue ->
                        selectedColor =
                            0xFF000000 or (red.toLong() shl 16) or (green.toLong() shl 8) or newBlue.toLong()
                        hexInput = String.format("%06X", selectedColor.toInt() and 0xFFFFFF)
                    })
            }
        },
        confirmButton = {
            Button(onClick = { onColorSelected(selectedColor) }) {
                Text(stringResource(R.string.common_done))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        })
}

@Composable
private fun ColorChannelSlider(
    label: String,
    description: String,
    value: Int,
    color: Color,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sliderState = rememberSliderState(
        value = value.toFloat(), steps = 0, trackRange = 0f..255f
    )
    LaunchedEffect(value) {
        if (sliderState.value != value.toFloat()) sliderState.value = value.toFloat()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            modifier = Modifier.width(20.dp)
        )
        Slider(
            state = sliderState,
            onValueChange = {
                sliderState.value = it
                onValueChange(it.toInt())
            },
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = description },
            enabled = true,
            onValueChangeFinished = null,
            colors = SliderDefaults.colors(),
            interactionSource = remember { MutableInteractionSource() })
        Text(
            "$value", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(32.dp)
        )
    }
}
