package com.ziegler.kighelper.ui.screens.onboarding

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.ui.components.LanguagePickerDialog
import com.ziegler.kighelper.ui.components.LanguageSelectionSurface
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import android.R as AndroidR

private const val TRANSLATION_GUIDE_URL =
    "https://github.com/Tairan4356/KigHelper/blob/master/docs/i18n/CONTRIBUTING.md"

@Composable
fun WelcomeStep(
    selectedLanguage: String?, onLanguageSelected: (String?) -> Unit, modifier: Modifier = Modifier
) {
    val baseContext = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val context = remember(baseContext, selectedLanguage) {
        AppLocaleStore.localizedContext(baseContext, selectedLanguage)
    }
    val pm = context.packageManager

    val appName = stringResource(R.string.app_name)

    var showLanguagePicker by remember { mutableStateOf(false) }

    val appIcon = remember(context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationIcon(context.applicationInfo).toBitmap().asImageBitmap()
            } else {
                @Suppress("DEPRECATION") pm.getApplicationIcon(context.packageName).toBitmap()
                    .asImageBitmap()
            }
        }.getOrNull()
    }

    var visible by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 800),
        label = "welcome_alpha"
    )

    LaunchedEffect(Unit) {
        delay(200.milliseconds)
        visible = true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        appIcon?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = stringResource(R.string.onboarding_welcome_icon_description),
                modifier = Modifier
                    .size(120.dp)
                    .alpha(alpha)
            )
        } ?: Image(
            painter = painterResource(id = AndroidR.drawable.sym_def_app_icon),
            contentDescription = stringResource(R.string.onboarding_welcome_icon_description),
            modifier = Modifier
                .size(120.dp)
                .alpha(alpha)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = appName,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.alpha(alpha)
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_tagline),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.alpha(alpha)
        )

        Spacer(modifier = Modifier.height(32.dp))

        LanguageSelectionSurface(
            selectedLanguage = selectedLanguage,
            onClick = { showLanguagePicker = true },
            modifier = Modifier.alpha(alpha)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_intro),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.alpha(alpha)
        )
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(selectedTag = selectedLanguage, onSelect = { language ->
            onLanguageSelected(language)
            showLanguagePicker = false
        }, onDismiss = { showLanguagePicker = false }, onHelpTranslate = {
            runCatching { uriHandler.openUri(TRANSLATION_GUIDE_URL) }
        })
    }
}
