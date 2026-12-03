package com.ziegler.kighelper.ui.screens.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.ui.SettingsViewModel
import com.ziegler.kighelper.ui.navigation.AppRoutes
import com.ziegler.kighelper.ui.navigation.TopLevelDestination
import com.ziegler.kighelper.ui.navigation.topLevelDestinations
import com.ziegler.kighelper.ui.utils.relaunchApplication
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** 设置页中的导航栏入口：按钮打开弹窗进行开关和拖拽排序。 */
@Composable
internal fun SettingsNavigationSection(
    settings: AppSettings, viewModel: SettingsViewModel
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    SettingSection(
        title = stringResource(R.string.settings_navigation_section),
        icon = Icons.Filled.DashboardCustomize
    ) {
        Text(
            stringResource(R.string.settings_navigation_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showDialog = true }, modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(stringResource(R.string.settings_navigation_customize))
        }
        Spacer(modifier = Modifier.size(16.dp))
        SettingSwitch(
            title = stringResource(R.string.settings_navigation_social_card_title),
            subtitle = stringResource(R.string.settings_navigation_social_card_desc),
            checked = settings.socialCardVisible,
            onCheckedChange = viewModel::updateSocialCardVisible
        )
    }

    if (showDialog) {
        NavigationCustomizationDialog(
            settings = settings,
            onPageEnabledChange = viewModel::updateNavigationPageEnabled,
            onOrderChange = viewModel::updateNavigationOrder,
            onDismiss = { showDialog = false },
            onComplete = { navigationChanged ->
                showDialog = false
                if (navigationChanged) {
                    context.relaunchApplication()
                }
            })
    }
}

/**
 * 导航栏配置弹窗。
 *
 * 页面开关立即生效；顺序在拖拽结束后持久化。列表顺序保留已隐藏页面，
 * 重新开启时回到原来的位置。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NavigationCustomizationDialog(
    settings: AppSettings,
    onPageEnabledChange: (String, Boolean) -> Unit,
    onOrderChange: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onComplete: (navigationChanged: Boolean) -> Unit
) {
    val destinationsByRoute = remember { topLevelDestinations.associateBy { it.route } }
    val initialOrder = remember { settings.navigationOrder }
    val initialDisabledRoutes = remember { settings.disabledNavigationRoutes }
    val localOrder = remember {
        mutableStateListOf<String>().apply {
            addAll(settings.navigationOrder)
        }
    }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(settings.navigationOrder) {
        if (!isDragging) {
            localOrder.clear()
            localOrder.addAll(settings.navigationOrder)
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazyListState
    ) { from, to ->
        if (from.index !in localOrder.indices || to.index !in localOrder.indices) {
            return@rememberReorderableLazyListState
        }
        localOrder.add(to.index, localOrder.removeAt(from.index))
    }

    val firstEnabledRoute = localOrder.firstOrNull { route ->
        route in destinationsByRoute && route !in settings.disabledNavigationRoutes
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    stringResource(R.string.settings_navigation_customize),
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    stringResource(R.string.settings_navigation_drag_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.size(16.dp))

                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = localOrder, key = { it }) { route ->
                        val destination = destinationsByRoute[route] ?: return@items
                        ReorderableItem(
                            state = reorderableState,
                            key = route,
                            animateItemModifier = Modifier.animateItem()
                        ) { dragging ->
                            val interactionSource = remember { MutableInteractionSource() }
                            NavigationPageRow(
                                destination = destination,
                                enabled = route !in settings.disabledNavigationRoutes,
                                isHome = route == firstEnabledRoute,
                                isDragging = dragging,
                                canDisable = route != AppRoutes.EDIT,
                                onEnabledChange = { enabled ->
                                    onPageEnabledChange(route, enabled)
                                },
                                dragHandleModifier = Modifier.draggableHandle(
                                    interactionSource = interactionSource,
                                    onDragStarted = { isDragging = true },
                                    onDragStopped = {
                                        isDragging = false
                                        onOrderChange(localOrder.toList())
                                    })
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.size(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        val navigationChanged =
                            localOrder.toList() != initialOrder || settings.disabledNavigationRoutes != initialDisabledRoutes
                        onComplete(navigationChanged)
                    }) {
                        Text(stringResource(R.string.common_done))
                    }
                }
            }
        }
    }
}

/** 单个导航页设置行：拖拽手柄、页面信息、首页标记和开关。 */
@Composable
private fun NavigationPageRow(
    destination: TopLevelDestination,
    enabled: Boolean,
    isHome: Boolean,
    isDragging: Boolean,
    canDisable: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    dragHandleModifier: Modifier
) {
    val elevation by animateDpAsState(
        targetValue = if (isDragging) 8.dp else 1.dp, label = "navigationPageElevation"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.DragIndicator,
                contentDescription = stringResource(R.string.settings_navigation_drag_handle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(24.dp)
                    .then(dragHandleModifier)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Icon(
                imageVector = destination.icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(destination.labelRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isHome) {
                        Spacer(modifier = Modifier.size(6.dp))
                        HomeBadge()
                    }
                }
                if (!canDisable) {
                    Text(
                        stringResource(R.string.settings_navigation_fixed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                } else if (!enabled) {
                    Text(
                        stringResource(R.string.settings_navigation_hidden),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
            if (canDisable) {
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }
        }
    }
}

@Composable
private fun HomeBadge() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Text(
            text = stringResource(R.string.settings_navigation_home),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}
