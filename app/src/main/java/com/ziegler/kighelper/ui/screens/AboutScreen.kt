package com.ziegler.kighelper.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.ziegler.kighelper.R

/**
 * 关于界面：展示 App 版本、开源协议及开发者链接
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    // 应用信息读取放入 remember，避免重组时重复访问 PackageManager
    val appInfo = remember(context) { context.loadAboutAppInfo() }
    val bLink = "https://space.bilibili.com/353197379"
    val githubLink = "https://github.com/Tairan4356/KigHelper"
    val qqGroupUrl = "https://qm.qq.com/q/qqN05HHWDK"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_title)) }, navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.common_back)
                    )
                }
            }, windowInsets = TopAppBarDefaults.windowInsets
            )
        }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. 应用信息
            if (appInfo.icon != null) {
                Image(
                    bitmap = appInfo.icon,
                    contentDescription = stringResource(R.string.about_app_icon_description),
                    modifier = Modifier
                        .size(80.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
            } else {
                Surface(
                    modifier = Modifier.size(80.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(appInfo.appName.take(1))
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                appInfo.appName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                stringResource(R.string.about_version, appInfo.versionName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = stringResource(R.string.about_description),
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.height(48.dp))

            // 2. 信息卡片列表

            InfoCard(
                title = stringResource(R.string.about_qq_group),
                subtitle = "1103795582",
                icon = R.drawable.qq,
                onClick = {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW, qqGroupUrl.toUri()
                        )
                    )
                })

            Spacer(modifier = Modifier.height(12.dp))

            InfoCard(
                title = stringResource(R.string.about_bilibili),
                subtitle = "@麒格Ler",
                icon = R.drawable.bilibili,
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, bLink.toUri()))
                })

            Spacer(modifier = Modifier.height(12.dp))

            InfoCard(
                title = stringResource(R.string.about_github),
                subtitle = "Tairan4356/KigHelper",
                icon = R.drawable.github,
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, githubLink.toUri()))
                })

            Spacer(modifier = Modifier.height(12.dp))

            // 3. 开源协议
            Card(
                modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = 0.5f
                    )
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.about_license_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.about_license_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                "© 2026 Ziegler. All Rights Reserved.",
                modifier = Modifier.padding(top = 24.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, subtitle: String, icon: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(), onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.padding(start = 12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

private data class AboutAppInfo(
    val appName: String, val versionName: String, val icon: ImageBitmap?
)

private fun Context.loadAboutAppInfo(): AboutAppInfo {
    val pm = packageManager
    val appPackageName = packageName
    val appName = applicationInfo.loadLabel(pm).toString()
    val versionName = pm.getVersionName(appPackageName)
    val icon = runCatching {
        pm.getApplicationIcon(appPackageName).toImageBitmap()
    }.getOrNull()

    return AboutAppInfo(
        appName = appName, versionName = versionName, icon = icon
    )
}

private fun PackageManager.getVersionName(packageName: String): String {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
        } else {
            @Suppress("DEPRECATION") getPackageInfo(packageName, 0).versionName
        } ?: "Unknown"
    }.getOrDefault("Unknown")
}

private fun Drawable.toImageBitmap(): ImageBitmap {
    if (this is BitmapDrawable) {
        return this.bitmap.asImageBitmap()
    }
    val bitmap = createBitmap(intrinsicWidth.coerceAtLeast(1), intrinsicHeight.coerceAtLeast(1))
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap.asImageBitmap()
}
