package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.ui.theme.FontType
import com.ziegler.kighelper.utils.InstalledFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontTypeSelector(
    selectedType: Int,
    selectedCustomFont: String?,
    onTypeSelected: (Int, String?) -> Unit,
    installedFonts: List<InstalledFont>,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    val builtinCount = FontType.entries.size
    val systemFontLabel = stringResource(FontType.SYSTEM.displayNameRes)
    val displayText = if (selectedType < builtinCount) {
        FontType.entries.getOrNull(selectedType)?.let { stringResource(it.displayNameRes) }
            ?: systemFontLabel
    } else {
        selectedCustomFont?.let { fontName ->
            installedFonts.firstOrNull { it.baseName == fontName }?.displayName ?: fontName
        } ?: systemFontLabel
    }

    ExposedDropdownMenuBox(
        expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier
    ) {
        ExpressiveOutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false }) {
            FontType.entries.forEachIndexed { index, fontType ->
                SettingDropdownMenuItem(
                    text = stringResource(fontType.displayNameRes), onClick = {
                        onTypeSelected(index, null)
                        expanded = false
                    })
            }
            if (installedFonts.isNotEmpty()) {
                installedFonts.forEachIndexed { index, font ->
                    SettingDropdownMenuItem(
                        text = font.displayName, onClick = {
                            onTypeSelected(builtinCount + index, font.baseName)
                            expanded = false
                        })
                }
            }
        }
    }
}
