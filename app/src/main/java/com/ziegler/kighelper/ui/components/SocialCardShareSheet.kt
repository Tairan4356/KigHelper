package com.ziegler.kighelper.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.SocialCardProfile
import com.ziegler.kighelper.data.socialshare.SocialCardShareCodec
import kotlinx.coroutines.launch

/**
 * 社交卡片分享面板：集合码图片与静态页链接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialCardShareSheet(
    profile: SocialCardProfile, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    val aggregate = rememberAggregateQrState(profile)
    val linkResult = remember(profile) { SocialCardShareCodec.encodeLink(profile) }
    val backgroundColor = rememberCardBackground(profile).toArgb()
    val textColor = cardTextColor(profile).toArgb()
    var rendering by remember { mutableStateOf(false) }
    val shareImageFailedMessage = stringResource(R.string.social_share_image_failed)
    val shareClipLabel = stringResource(R.string.social_share_clip_label)
    val linkCopiedMessage = stringResource(R.string.social_share_link_copied)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.QrCode,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = stringResource(R.string.social_share_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center
            ) {
                val bitmap = aggregate.bitmap
                if (bitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(), contentDescription = stringResource(
                                R.string.social_card_aggregate_qr_desc
                            ), modifier = Modifier.size(220.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (aggregate.overflow) {
                                stringResource(R.string.social_share_overflow_title)
                            } else {
                                stringResource(R.string.social_share_failed_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (aggregate.overflow) {
                                stringResource(R.string.social_share_overflow_desc)
                            } else {
                                stringResource(R.string.social_share_failed_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (aggregate.overflow) {
                val maxUrlBytes =
                    aggregate.result.maxUrlBytes ?: SocialCardShareCodec.MAX_QR_URL_BYTES
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.social_share_capacity),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.social_share_bytes, aggregate.result.urlBytes, maxUrlBytes
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (aggregate.overflow) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = {
                        (aggregate.result.urlBytes.toFloat() / maxUrlBytes).coerceIn(0f, 1f)
                    }, modifier = Modifier.fillMaxWidth(), color = if (aggregate.overflow) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                if (aggregate.result.signatureTruncated && !aggregate.overflow) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.social_share_signature_truncated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    val bitmap = aggregate.bitmap ?: return@Button
                    rendering = true
                    scope.launch {
                        runCatching {
                            val file = SocialCardShareRenderer.render(
                                context = context,
                                profile = profile,
                                qrBitmap = bitmap,
                                backgroundColor = backgroundColor,
                                textColor = textColor
                            )
                            shareImage(context, file)
                        }.onFailure {
                            Toast.makeText(
                                context, shareImageFailedMessage, Toast.LENGTH_SHORT
                            ).show()
                        }
                        rendering = false
                    }
                },
                enabled = aggregate.bitmap != null && !rendering,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (rendering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.size(10.dp))
                    Text(stringResource(R.string.social_share_generating))
                } else {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.size(10.dp))
                    Text(stringResource(R.string.social_share_image_action))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(
                        ClipData.newPlainText(
                            shareClipLabel, linkResult.url
                        )
                    )
                    Toast.makeText(
                        context, linkCopiedMessage, Toast.LENGTH_SHORT
                    ).show()
                }, modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.size(10.dp))
                Text(stringResource(R.string.social_share_copy_link))
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                stringResource(R.string.social_share_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun shareImage(context: Context, file: java.io.File) {
    val uri = FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("social card", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(intent, context.getString(R.string.social_share_chooser))
    )
}
