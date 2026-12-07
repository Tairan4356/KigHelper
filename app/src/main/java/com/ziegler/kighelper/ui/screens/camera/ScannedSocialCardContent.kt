package com.ziegler.kighelper.ui.screens.camera

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.SocialPlatformIcons
import com.ziegler.kighelper.data.scan.ScannedContent
import com.ziegler.kighelper.data.socialshare.SocialCardShareCodec
import com.ziegler.kighelper.data.socialshare.SocialPlatformShareIds
import com.ziegler.kighelper.utils.SocialPlatformLauncher

/**
 * 把集合码内容显示为联系方式卡片列表。
 *
 * 与 docs/card/index.html 保持一致：不展示二维码，只列出平台、账号、
 * 可跳转链接以及跳转、复制链接和复制 ID 操作。
 */
@Composable
internal fun SocialCardScanContent(content: ScannedContent.SocialCard) {
    val payload = content.payload
    Column(
        modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = stringResource(
                R.string.camera_scan_source, stringResource(R.string.app_name)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CardHero(payload)
        ContactList(payload.contacts)
    }
}

@Composable
private fun CardHero(payload: SocialCardShareCodec.SharePayload) {
    Surface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = payload.nickname.ifBlank {
                    stringResource(R.string.camera_unnamed_card)
                },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (payload.signature.isNotBlank()) {
                Text(
                    text = payload.signature,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (payload.nicknameTruncated || payload.signatureTruncated) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = stringResource(R.string.camera_content_trimmed),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactList(contacts: List<SocialCardShareCodec.ShareContact>) {
    Column(
        modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.camera_contacts),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Text(
                    text = if (contacts.isEmpty()) {
                        stringResource(R.string.camera_no_platforms)
                    } else {
                        pluralStringResource(
                            R.plurals.camera_platform_count, contacts.size, contacts.size
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (contacts.isEmpty()) {
            EmptyContacts()
        } else {
            contacts.forEach { contact ->
                ScannedContactCard(contact)
            }
        }
    }
}

@Composable
private fun ScannedContactCard(contact: SocialCardShareCodec.ShareContact) {
    val context = LocalContext.current
    val idCopiedMessage = stringResource(R.string.camera_id_copied)
    val wechatIdCopiedMessage = stringResource(R.string.camera_wechat_id_copied)
    val noAppForLinkMessage = stringResource(R.string.camera_no_app_for_link)
    val linkCopiedMessage = stringResource(R.string.camera_link_copied)
    val iconKey = SocialPlatformShareIds.iconKeyOf(contact.platformId)
    val defaultPlatformName = stringResource(R.string.widget_platform_fallback)
    val platformName = if (contact.platformId == SocialPlatformShareIds.DEFAULT) {
        defaultPlatformName
    } else {
        SocialPlatformShareIds.displayNameOf(contact.platformId)
    }
    val displayName = contact.displayName.ifBlank { platformName }
    val target = contact.target?.trim().orEmpty()
    val handle = contact.handle.trim()
    val openValue = target.ifBlank { handle }
    val accent = platformAccent(contact.platformId)
    val cardColor =
        accent.copy(alpha = 0.10f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    val iconColor =
        accent.copy(alpha = 0.26f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHighest)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            width = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = iconColor,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(
                        modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(SocialPlatformIcons.iconRes(iconKey)),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (displayName != platformName && !displayName.contains(
                                platformName, ignoreCase = true
                            )
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ) {
                                Text(
                                    text = platformName,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(
                                        horizontal = 8.dp, vertical = 3.dp
                                    )
                                )
                            }
                        }
                    }
                    if (handle.isNotBlank() && handle != target) {
                        Text(
                            text = handle,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (handle.isNotBlank() && handle != target) {
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(
                        onClick = {
                            copyText(context, handle)
                            Toast.makeText(
                                context, idCopiedMessage, Toast.LENGTH_SHORT
                            ).show()
                        }, contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.camera_copy_id),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (target.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = target,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (openValue.isNotBlank()) {
                    Button(
                        onClick = {
                            val opened = SocialPlatformLauncher.openScannedContent(
                                context, openValue, iconKey
                            )
                            if (opened) {
                                if (iconKey == SocialPlatformIcons.KEY_WECHAT && handle.isNotBlank()) {
                                    copyText(context, handle)
                                    Toast.makeText(
                                        context, wechatIdCopiedMessage, Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                Toast.makeText(
                                    context, noAppForLinkMessage, Toast.LENGTH_SHORT
                                ).show()
                            }
                        }, modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.camera_open))
                    }
                }
                if (target.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            copyText(context, target)
                            Toast.makeText(
                                context, linkCopiedMessage, Toast.LENGTH_SHORT
                            ).show()
                        }, modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.camera_copy_link))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyContacts() {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Link,
                contentDescription = null,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = stringResource(R.string.camera_no_contacts),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** 与静态卡片页保持一致的平台强调色。 */
private fun platformAccent(platformId: Int): Color = when (platformId) {
    1 -> Color(0xFF8FC4FF)
    2 -> Color(0xFF8FE3A8)
    3 -> Color(0xFFFFA8CD)
    4 -> Color(0xFFC7B5FF)
    5 -> Color(0xFFFFC083)
    6 -> Color(0xFFE5E9F2)
    7 -> Color(0xFFA9C7FF)
    8 -> Color(0xFFFFB0C2)
    9 -> Color(0xFF9CDDF7)
    else -> Color(0xFFF3B8D0)
}
