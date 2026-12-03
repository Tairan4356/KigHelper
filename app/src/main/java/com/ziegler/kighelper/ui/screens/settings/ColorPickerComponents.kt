package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ziegler.kighelper.R

@Composable
fun ColorModeSelector(
    colorMode: Int, onColorModeChange: (Int) -> Unit, modifier: Modifier = Modifier
) {
    SettingConnectedButtonGroup(
        options = listOf(
            stringResource(R.string.settings_color_mode_system),
            stringResource(R.string.settings_color_mode_preset),
            stringResource(R.string.settings_color_mode_custom)
        ), selectedIndex = colorMode, onSelected = onColorModeChange, modifier = modifier
    )
}