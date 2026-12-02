package com.ziegler.kighelper.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.i18n.AppLanguageOption
import com.ziegler.kighelper.i18n.LanguageCatalog
import com.ziegler.kighelper.i18n.TranslationQuality

/** 语言标识：优先使用 Emoji 国旗，英文使用 EN 标识，系统语言使用地球图标。 */
@Composable
fun LanguageBadge(
    option: AppLanguageOption?, modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.size(32.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                option == null -> Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = stringResource(R.string.language_system_icon_description),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )

                option.flagEmoji != null -> Text(
                    text = option.flagEmoji, fontSize = 20.sp
                )

                option.badge != null -> Text(
                    text = option.badge,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                else -> Text(
                    text = option.tag.take(2).uppercase(),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * 机器翻译标识。
 *
 * 只对 machine 语言显示一个机器人图标，不再展示文字徽章；人工翻译不显示任何标识。
 */
@Composable
fun MachineTranslationIcon(
    quality: TranslationQuality, modifier: Modifier = Modifier
) {
    if (quality != TranslationQuality.MACHINE) return
    Icon(
        imageVector = Icons.Filled.SmartToy,
        contentDescription = stringResource(R.string.language_quality_machine),
        tint = MaterialTheme.colorScheme.secondary,
        modifier = modifier.size(18.dp)
    )
}

/**
 * 可复用的语言选择入口。
 *
 * 欢迎页和设置页共用这个 Surface；点击行为、语言展示、系统语言状态和
 * 翻译质量徽章都在这里统一维护。
 */
@Composable
fun LanguageSelectionSurface(
    selectedLanguage: String?, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val selectedOption = LanguageCatalog.optionForTag(context, selectedLanguage)
    val systemOption = LanguageCatalog.systemOption(context)
    val displayedQuality = selectedOption?.quality ?: systemOption.quality

    Surface(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LanguageBadge(option = selectedOption)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedOption?.nativeName
                        ?: stringResource(R.string.language_follow_system),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = selectedOption?.englishName ?: stringResource(
                        R.string.language_follow_system_current, systemOption.nativeName
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (displayedQuality == TranslationQuality.MACHINE) {
                Spacer(modifier = Modifier.width(8.dp))
                MachineTranslationIcon(quality = displayedQuality)
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
    }
}

/** 设置页使用的完整语言选择弹窗。 */
@Composable
fun LanguagePickerDialog(
    selectedTag: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    onHelpTranslate: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val options = LanguageCatalog.options(context)
    val systemLanguage = LanguageCatalog.systemOption(context)

    AlertDialog(onDismissRequest = onDismiss, text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LanguageChoiceRow(
                option = null,
                title = stringResource(R.string.language_follow_system),
                subtitle = stringResource(
                    R.string.language_follow_system_current, systemLanguage.nativeName
                ),
                quality = systemLanguage.quality,
                selected = selectedTag == null,
                onClick = {
                    onSelect(null)
                    onDismiss()
                })
            options.forEach { option ->
                LanguageChoiceRow(
                    option = option,
                    title = option.nativeName,
                    subtitle = option.englishName,
                    quality = option.quality,
                    selected = option.tag == selectedTag,
                    onClick = {
                        onSelect(option.tag)
                        onDismiss()
                    })
            }
            Spacer(modifier = Modifier.size(4.dp))
            val iconId = "smartToyIcon"
            val text = buildAnnotatedString {
                appendInlineContent(iconId, "[icon]")
                append(" ")
                append(stringResource(R.string.language_machine_warning))
            }
            val inlineContent = mapOf(
                iconId to InlineTextContent(
                    Placeholder(
                        width = 16.sp,
                        height = 16.sp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.SmartToy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                })
            Text(
                text = text,
                inlineContent = inlineContent,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onHelpTranslate != null) {
                TextButton(onClick = onHelpTranslate) {
                    Text(stringResource(R.string.language_help_translate))
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.common_done))
        }
    })
}

@Composable
private fun LanguageChoiceRow(
    option: AppLanguageOption?,
    title: String,
    subtitle: String,
    quality: TranslationQuality,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LanguageBadge(option = option)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = subtitle, style = MaterialTheme.typography.bodySmall, color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        if (quality == TranslationQuality.MACHINE) {
            Spacer(modifier = Modifier.width(8.dp))
            MachineTranslationIcon(quality = quality)
            Spacer(modifier = Modifier.width(6.dp))
        }
    }
}
