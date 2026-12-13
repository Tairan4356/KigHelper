package com.ziegler.kighelper.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.smarttoolfactory.cropper.model.AspectRatio
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.CardTemplates
import com.ziegler.kighelper.data.SocialCardProfile
import com.ziegler.kighelper.data.SocialContact
import com.ziegler.kighelper.data.socialshare.SocialCardShareCodec
import com.ziegler.kighelper.ui.components.ColorPickerDialog
import com.ziegler.kighelper.ui.components.CropRequest
import com.ziegler.kighelper.ui.components.CropShape
import com.ziegler.kighelper.ui.components.ExpressiveOutlinedTextField
import com.ziegler.kighelper.ui.components.ImageCropperDialog
import com.ziegler.kighelper.ui.components.SocialCard
import com.ziegler.kighelper.ui.screens.settings.SettingSection
import com.ziegler.kighelper.ui.screens.settings.SettingSwitch
import com.ziegler.kighelper.ui.screens.socialedit.ContactEditor
import com.ziegler.kighelper.ui.screens.socialedit.SocialCardEditDefaults
import com.ziegler.kighelper.ui.screens.socialedit.TemplateThumb
import com.ziegler.kighelper.widget.SocialCardWidgetReceiver
import com.ziegler.kighelper.widget.SocialCardWidgetReceiverLarge
import java.io.File
import java.util.UUID
import kotlin.math.ceil

private const val TAG_AVATAR = SocialCardEditDefaults.TAG_AVATAR
private const val TAG_BACKGROUND = SocialCardEditDefaults.TAG_BACKGROUND
private const val TAG_QR_PREFIX = SocialCardEditDefaults.TAG_QR_PREFIX
private const val TAG_ICON_PREFIX = SocialCardEditDefaults.TAG_ICON_PREFIX
private val AVATAR_CROP_SHAPES = SocialCardEditDefaults.AVATAR_CROP_SHAPES
private const val ACTION_PIN_WIDGET_RESULT = "com.ziegler.kighelper.ACTION_PIN_WIDGET_RESULT"
private const val REQUEST_CODE_PIN_4X2 = 0
private const val REQUEST_CODE_PIN_4X4 = 1

/**
 * 编辑社交卡片信息页面。
 *
 * 解耦：本页面只接收初始资料和保存回调，不直接持有 ViewModel；
 * 所有持久化操作由父级在 [onSave] 中完成。
 *
 * @param initialProfile 进入页面时的初始资料
 * @param onBack 返回回调
 * @param onSave 保存回调，传入更新后的资料 + 待写入的图片 URI
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SocialCardEditScreen(
    initialProfile: SocialCardProfile, onBack: () -> Unit, onSave: (
        profile: SocialCardProfile, avatarUri: Uri?, backgroundUri: Uri?, qrCodeUris: Map<String, Uri>, iconUris: Map<String, Uri>
    ) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val context = LocalContext.current
    val pinUnsupportedMessage = stringResource(R.string.social_edit_pin_unsupported)
    val pinFailedMessage = stringResource(R.string.social_edit_pin_failed)
    val keyboardController = LocalSoftwareKeyboardController.current

    // 文本字段：使用 rememberSaveable 以在进程回收后仍能恢复
    var nickname by rememberSaveable { mutableStateOf(initialProfile.nickname) }
    var signature by rememberSaveable { mutableStateOf(initialProfile.signature) }

    // 图片相关：使用 remember，Uri 难以序列化
    var avatarPath by remember { mutableStateOf(initialProfile.avatarPath) }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }
    var templateIndex by rememberSaveable { mutableIntStateOf(initialProfile.templateIndex) }
    var customBackgroundPath by remember { mutableStateOf(initialProfile.customBackgroundPath) }
    var customColor by rememberSaveable { mutableLongStateOf(initialProfile.customColor) }
    var backgroundUri by remember { mutableStateOf<Uri?>(null) }

    val contacts = remember {
        mutableStateListOf<SocialContact>().apply { addAll(initialProfile.contacts) }
    }
    // null 表示默认全选；用户手动调整后保存为显式集合。
    var aggregateContactIds by remember { mutableStateOf(initialProfile.aggregateContactIds) }
    var showAggregate by rememberSaveable { mutableStateOf(initialProfile.showAggregate) }
    val qrCodeUris = remember { mutableStateMapOf<String, Uri>() }
    val iconUris = remember { mutableStateMapOf<String, Uri>() }
    // 临时移除自定义图标的 contactId 集合（保存时通知 Repository 清理）
    val removedIconIds = remember { mutableStateListOf<String>() }

    var pendingQrContactId by remember { mutableStateOf<String?>(null) }
    var pendingIconContactId by remember { mutableStateOf<String?>(null) }

    // 当前裁剪请求；非空时弹出 ImageCropperDialog
    var cropRequest by remember { mutableStateOf<CropRequest?>(null) }

    val pickAvatar =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                cropRequest = CropRequest(
                    inputUri = uri,
                    aspectRatio = AspectRatio(1f),
                    defaultShape = CropShape.OVAL,
                    selectableShapes = AVATAR_CROP_SHAPES,
                    tag = TAG_AVATAR
                )
            }
        }
    val pickBackground =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                cropRequest = CropRequest(
                    inputUri = uri,
                    aspectRatio = AspectRatio.Original,
                    defaultShape = CropShape.RECT,
                    tag = TAG_BACKGROUND
                )
            }
        }
    val pickQrLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val contactId = pendingQrContactId
            if (uri != null && contactId != null) {
                cropRequest = CropRequest(
                    inputUri = uri,
                    aspectRatio = AspectRatio(1f),
                    defaultShape = CropShape.RECT,
                    tag = TAG_QR_PREFIX + contactId
                )
            }
            pendingQrContactId = null
        }
    val pickIconLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val contactId = pendingIconContactId
            if (uri != null && contactId != null) {
                cropRequest = CropRequest(
                    inputUri = uri,
                    aspectRatio = AspectRatio(1f),
                    defaultShape = CropShape.OVAL,
                    selectableShapes = AVATAR_CROP_SHAPES,
                    tag = TAG_ICON_PREFIX + contactId
                )
            }
            pendingIconContactId = null
        }

    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }

    // 输入法可见时拦截返回键，先收起输入法而不是直接返回上一级
    val isImeVisible = WindowInsets.isImeVisible
    BackHandler(enabled = isImeVisible) {
        keyboardController?.hide()
    }

    fun handleSave() {
        // 把「移除自定义图标」的 contact 在 contacts 中清掉 customIconPath
        val finalContacts = contacts.map { c ->
            if (c.id in removedIconIds) c.copy(customIconPath = null) else c
        }
        val finalProfile = SocialCardProfile(
            nickname = nickname.trim(),
            signature = signature.trim(),
            avatarPath = avatarPath,
            templateIndex = templateIndex,
            customBackgroundPath = customBackgroundPath,
            customColor = customColor,
            contacts = finalContacts,
            aggregateContactIds = aggregateContactIds,
            showAggregate = showAggregate
        )
        onSave(finalProfile, avatarUri, backgroundUri, qrCodeUris.toMap(), iconUris.toMap())
        onBack()
    }

    /**
     * 检测当前编辑状态相对于 [initialProfile] 是否有任何未保存的修改。
     * 用于在返回时决定是否弹出二次确认弹窗。
     */
    fun hasUnsavedChanges(): Boolean {
        if (nickname.trim() != initialProfile.nickname) return true
        if (signature.trim() != initialProfile.signature) return true
        if (avatarPath != initialProfile.avatarPath) return true
        if (avatarUri != null) return true
        if (templateIndex != initialProfile.templateIndex) return true
        if (customBackgroundPath != initialProfile.customBackgroundPath) return true
        if (customColor != initialProfile.customColor) return true
        if (backgroundUri != null) return true
        if (showAggregate != initialProfile.showAggregate) return true
        val initialAggregateIds =
            initialProfile.aggregateContactIds ?: initialProfile.contacts.map { it.id }.toSet()
        val currentAggregateIds = aggregateContactIds ?: contacts.map { it.id }.toSet()
        if (currentAggregateIds != initialAggregateIds) return true

        // 联系人列表差异检测
        val current = contacts.toList()
        val initial = initialProfile.contacts
        if (current.size != initial.size) return true
        // 按 id 配对比较；顺序变化不算修改
        val initialById = initial.associateBy { it.id }
        current.forEach { c ->
            val other = initialById[c.id] ?: return true
            if (c.displayName != other.displayName) return true
            if (c.iconKey != other.iconKey) return true
            if (c.handle != other.handle) return true
            // customIconPath 视为已修改：无论用户上传新图标还是主动移除
            if (c.customIconPath != other.customIconPath) return true
            // qrCodePath 若被新上传 URI 覆盖，视为已修改
            if (qrCodeUris[c.id] != null) return true
            if (c.qrCodePath != other.qrCodePath) return true
        }
        if (removedIconIds.isNotEmpty()) return true
        if (iconUris.isNotEmpty()) return true

        return false
    }

    fun handleBack() {
        if (hasUnsavedChanges()) showDiscardConfirm = true else onBack()
    }

    val appWidgetManager = remember(context) { AppWidgetManager.getInstance(context) }

    fun pinWidgetToHomeScreen(receiver: Class<out AppWidgetProvider>, requestCode: Int) {
        val provider = ComponentName(context, receiver)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) {
            Toast.makeText(
                context, pinUnsupportedMessage, Toast.LENGTH_SHORT
            ).show()
            return
        }
        // 用户完成摆放时通知应用的回调（操作失败时不会回调）
        val successCallback = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(ACTION_PIN_WIDGET_RESULT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pinned = appWidgetManager.requestPinAppWidget(provider, null, successCallback)
        if (!pinned) {
            Toast.makeText(
                context, pinFailedMessage, Toast.LENGTH_SHORT
            ).show()
        }
    }

    // 仅在有未保存修改时拦截系统返回（弹确认框）；
    // 无修改时放行，由 NavHost 的 popExitTransition 提供预见式返回滑动动画
    BackHandler(enabled = hasUnsavedChanges()) { showDiscardConfirm = true }

    // 当前预览资料：把 Uri 转成字符串供 SocialCard 直接加载
    val previewProfile = SocialCardProfile(
        nickname = nickname,
        signature = signature,
        avatarPath = avatarPath ?: avatarUri?.toString(),
        templateIndex = templateIndex,
        customBackgroundPath = customBackgroundPath ?: backgroundUri?.toString(),
        customColor = customColor,
        contacts = contacts.map { c ->
            val pendingQr = qrCodeUris[c.id]
            val pendingIcon = iconUris[c.id]
            c.copy(
                qrCodePath = pendingQr?.toString() ?: c.qrCodePath,
                qrContent = if (pendingQr != null) null else c.qrContent,
                qrContentChecked = if (pendingQr != null) false else c.qrContentChecked,
                customIconPath = pendingIcon?.toString() ?: c.customIconPath
            )
        },
        aggregateContactIds = aggregateContactIds,
        showAggregate = showAggregate
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection), topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.social_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = ::handleBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = ::handleSave) {
                        Icon(Icons.Filled.Check, stringResource(R.string.common_save))
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // 实时预览
            SocialCard(profile = previewProfile, showEditHint = false)
            Spacer(Modifier.height(16.dp))

            // ===== 基本信息 =====
            SettingSection(
                title = stringResource(R.string.social_edit_basic_info),
                icon = Icons.Filled.AccountCircle
            ) {
                ExpressiveOutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text(stringResource(R.string.social_edit_nickname)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                ExpressiveOutlinedTextField(
                    value = signature,
                    onValueChange = { signature = it },
                    label = { Text(stringResource(R.string.social_edit_signature)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))

                // 头像
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .clickable { pickAvatar.launch(arrayOf("image/*")) },
                        contentAlignment = Alignment.Center
                    ) {
                        val avatarModel: Any? = avatarPath?.let { File(it) } ?: avatarUri
                        if (avatarModel != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(avatarModel).build(),
                                contentDescription = stringResource(R.string.social_edit_avatar),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.social_edit_add_avatar),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text(
                            stringResource(R.string.social_edit_avatar),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            stringResource(R.string.social_edit_change_avatar_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (avatarPath != null || avatarUri != null) {
                            TextButton(onClick = {
                                avatarPath = null
                                avatarUri = null
                            }) { Text(stringResource(R.string.social_edit_remove_avatar)) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ===== 模板 =====
            SettingSection(
                title = stringResource(R.string.social_edit_templates), icon = Icons.Filled.Palette
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        val hasCustomBg = customBackgroundPath != null || backgroundUri != null
                        TemplateThumb(
                            name = stringResource(R.string.social_edit_template_custom),
                            background = null,
                            customImageModel = customBackgroundPath?.let { File(it) }
                                ?: backgroundUri,
                            selected = templateIndex == SocialCardProfile.CUSTOM_TEMPLATE_INDEX,
                            onClick = {
                                templateIndex = SocialCardProfile.CUSTOM_TEMPLATE_INDEX
                                if (!hasCustomBg) pickBackground.launch(arrayOf("image/*"))
                            })
                    }
                    item {
                        // 自适应选项：使用 MaterialTheme 的 primary 颜色（默认选项）
                        TemplateThumb(
                            name = stringResource(R.string.social_edit_template_adaptive),
                            background = MaterialTheme.colorScheme.primary,
                            selected = templateIndex == SocialCardProfile.ADAPTIVE_TEMPLATE_INDEX,
                            onClick = {
                                templateIndex = SocialCardProfile.ADAPTIVE_TEMPLATE_INDEX
                                customBackgroundPath = null
                                backgroundUri = null
                            })
                    }
                    items(CardTemplates.presets.size) { index ->
                        val template = CardTemplates.presets[index]
                        TemplateThumb(
                            name = stringResource(template.labelRes),
                            background = template.background,
                            selected = templateIndex == index,
                            onClick = {
                                templateIndex = index
                                customBackgroundPath = null
                                backgroundUri = null
                            })
                    }
                    item {
                        // 自定义颜色选项
                        TemplateThumb(
                            name = stringResource(R.string.social_edit_template_custom_color),
                            background = Color(customColor),
                            selected = templateIndex == SocialCardProfile.CUSTOM_COLOR_TEMPLATE_INDEX,
                            onClick = {
                                templateIndex = SocialCardProfile.CUSTOM_COLOR_TEMPLATE_INDEX
                                customBackgroundPath = null
                                backgroundUri = null
                                showColorPicker = true
                            })
                    }
                }
                if (templateIndex == SocialCardProfile.CUSTOM_TEMPLATE_INDEX) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { pickBackground.launch(arrayOf("image/*")) }) {
                        Icon(
                            Icons.Filled.Image,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.social_edit_choose_background))
                    }
                }
                if (templateIndex == SocialCardProfile.CUSTOM_COLOR_TEMPLATE_INDEX) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { showColorPicker = true }) {
                        Icon(
                            Icons.Filled.Palette,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.social_edit_choose_color))
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ===== 社交平台 =====
            SettingSection(
                title = stringResource(R.string.social_edit_platforms), icon = Icons.Filled.Group
            ) {
                contacts.forEach { contact ->
                    ContactEditor(
                        contact = contact,
                        qrPreviewModel = qrCodeUris[contact.id]
                            ?: contact.qrCodePath?.let { File(it) },
                        iconPreviewModel = iconUris[contact.id]
                            ?: contact.customIconPath?.let { File(it) },
                        onRename = { newName ->
                            val idx = contacts.indexOfFirst { it.id == contact.id }
                            if (idx >= 0) contacts[idx] = contacts[idx].copy(displayName = newName)
                        },
                        onIconKeyChange = { newKey ->
                            val idx = contacts.indexOfFirst { it.id == contact.id }
                            if (idx >= 0) {
                                contacts[idx] = contacts[idx].copy(iconKey = newKey)
                                iconUris.remove(contact.id)
                                removedIconIds.remove(contact.id)
                                if (contacts[idx].customIconPath != null) {
                                    contacts[idx] = contacts[idx].copy(customIconPath = null)
                                    removedIconIds.add(contact.id)
                                }
                            }
                        },
                        onUploadIcon = {
                            pendingIconContactId = contact.id
                            pickIconLauncher.launch(arrayOf("image/*"))
                        },
                        onRemoveCustomIcon = {
                            iconUris.remove(contact.id)
                            val idx = contacts.indexOfFirst { it.id == contact.id }
                            if (idx >= 0) {
                                contacts[idx] = contacts[idx].copy(customIconPath = null)
                            }
                            removedIconIds.add(contact.id)
                        },
                        onHandleChange = { newHandle ->
                            val idx = contacts.indexOfFirst { it.id == contact.id }
                            if (idx >= 0) contacts[idx] = contacts[idx].copy(handle = newHandle)
                        },
                        onPickQr = {
                            pendingQrContactId = contact.id
                            pickQrLauncher.launch(arrayOf("image/*"))
                        },
                        onRemoveQr = {
                            qrCodeUris.remove(contact.id)
                            val idx = contacts.indexOfFirst { it.id == contact.id }
                            if (idx >= 0) {
                                contacts[idx] = contacts[idx].copy(
                                    qrCodePath = null, qrContent = null, qrContentChecked = false
                                )
                            }
                        },
                        onDelete = {
                            qrCodeUris.remove(contact.id)
                            iconUris.remove(contact.id)
                            removedIconIds.remove(contact.id)
                            contacts.removeAll { it.id == contact.id }
                            aggregateContactIds = aggregateContactIds?.minus(contact.id)
                        })
                    Spacer(Modifier.height(12.dp))
                }

                FilledTonalButton(
                    onClick = {
                        val newContact = SocialContact(
                            id = UUID.randomUUID().toString(), displayName = ""
                        )
                        contacts.add(newContact)
                        aggregateContactIds = aggregateContactIds?.plus(newContact.id)
                    }, modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.social_edit_add_platform))
                }
            }

            Spacer(Modifier.height(16.dp))

            // ===== 集合码 =====
            SettingSection(
                title = stringResource(R.string.social_edit_aggregate), icon = Icons.Filled.QrCode2
            ) {
                SettingSwitch(
                    title = stringResource(R.string.social_edit_show_aggregate),
                    subtitle = stringResource(R.string.social_edit_show_aggregate_desc),
                    checked = showAggregate,
                    onCheckedChange = { showAggregate = it })

                if (showAggregate) {
                    Spacer(Modifier.height(16.dp))
                    val allContactIds = contacts.map { it.id }.toSet()
                    val selectedIds = aggregateContactIds ?: allContactIds
                    val aggregateResult = remember(previewProfile) {
                        SocialCardShareCodec.encodeQr(previewProfile)
                    }
                    val maxUrlBytes =
                        aggregateResult.maxUrlBytes ?: SocialCardShareCodec.MAX_QR_URL_BYTES
                    val capacityPercent =
                        ceil(aggregateResult.urlBytes.toFloat() / maxUrlBytes * 100f).toInt()

                    Text(
                        text = stringResource(R.string.social_edit_aggregate_select),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (contacts.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.social_edit_no_platforms),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            contacts.chunked(2).forEach { rowContacts ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowContacts.forEach { contact ->
                                        val onToggle = {
                                            aggregateContactIds = if (contact.id in selectedIds) {
                                                selectedIds - contact.id
                                            } else {
                                                selectedIds + contact.id
                                            }
                                        }
                                        AggregateContactCell(
                                            contact = contact,
                                            checked = contact.id in selectedIds,
                                            onToggle = onToggle,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowContacts.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.social_edit_qr_capacity),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$capacityPercent%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (aggregateResult.overflow) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = {
                            (aggregateResult.urlBytes.toFloat() / maxUrlBytes).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (aggregateResult.overflow) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    if (aggregateResult.signatureTruncated && !aggregateResult.overflow) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.social_edit_signature_truncated),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (aggregateResult.overflow) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.social_edit_overflow),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ===== 添加到主屏幕 =====
            SettingSection(
                title = stringResource(R.string.social_edit_home_screen),
                icon = Icons.Filled.Widgets
            ) {
                Text(
                    text = stringResource(R.string.social_edit_home_screen_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            pinWidgetToHomeScreen(
                                SocialCardWidgetReceiver::class.java, REQUEST_CODE_PIN_4X2
                            )
                        }, modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.Widgets,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.social_edit_add_small))
                    }
                    FilledTonalButton(
                        onClick = {
                            pinWidgetToHomeScreen(
                                SocialCardWidgetReceiverLarge::class.java, REQUEST_CODE_PIN_4X4
                            )
                        }, modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.Widgets,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.social_edit_add_large))
                    }
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.social_edit_discard_title)) },
            text = { Text(stringResource(R.string.social_edit_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardConfirm = false
                    onBack()
                }) { Text(stringResource(R.string.social_edit_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.social_edit_continue))
                }
            })
    }

    // 图片裁剪对话框：选完图片后弹出，裁剪完成回调中按 tag 分发到对应字段
    ImageCropperDialog(request = cropRequest, onResult = { resultUri, tag ->
        when {
            tag == TAG_AVATAR -> {
                avatarUri = resultUri
                avatarPath = null
            }

            tag == TAG_BACKGROUND -> {
                backgroundUri = resultUri
                customBackgroundPath = null
            }

            tag?.startsWith(TAG_QR_PREFIX) == true -> {
                val contactId = tag.removePrefix(TAG_QR_PREFIX)
                qrCodeUris[contactId] = resultUri
                val idx = contacts.indexOfFirst { it.id == contactId }
                if (idx >= 0) {
                    contacts[idx] = contacts[idx].copy(
                        qrContent = null, qrContentChecked = false
                    )
                }
            }

            tag?.startsWith(TAG_ICON_PREFIX) == true -> {
                val contactId = tag.removePrefix(TAG_ICON_PREFIX)
                iconUris[contactId] = resultUri
                removedIconIds.remove(contactId)
                // 清掉旧的 customIconPath，避免预览时仍加载旧文件
                val idx = contacts.indexOfFirst { it.id == contactId }
                if (idx >= 0) {
                    contacts[idx] = contacts[idx].copy(customIconPath = null)
                }
            }
        }
        cropRequest = null
    }, onDismiss = { cropRequest = null })

    // 颜色选择器对话框
    if (showColorPicker) {
        ColorPickerDialog(initialColor = customColor, onColorSelected = { selectedColor ->
            customColor = selectedColor
            showColorPicker = false
        }, onDismiss = { showColorPicker = false })
    }
}

@Composable
private fun AggregateContactCell(
    contact: SocialContact, checked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
        ) {
            Text(
                text = contact.displayName.ifBlank {
                    stringResource(R.string.social_edit_unnamed_platform)
                },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (contact.handle.isNotBlank()) {
                Text(
                    text = contact.handle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
