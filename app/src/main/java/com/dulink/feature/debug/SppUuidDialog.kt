package com.dulink.feature.debug

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.data.InputPreferences
import com.dulink.core.data.StandardSppUuid
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.util.UUID

/** 校验完整 UUID；只接受 8-4-4-4-12 标准写法（大小写均可）。 */
private fun parsedSppUuid(value: String): UUID? {
    val text = value.trim()
    val parsed = runCatching { UUID.fromString(text) }.getOrNull() ?: return null
    return if (parsed.toString().equals(text, ignoreCase = true)) parsed else null
}

/**
 * SPP 连接前的统一 UUID 确认弹框：
 * - 默认带出上次使用的 UUID（记忆），可一键恢复标准 1101；
 * - 命名保存多个 UUID 配置，点击即选中，也支持删除；
 * - 确认时校验格式并把当前 UUID 写回偏好，供下次与其它入口共用。
 */
@Composable
fun SppUuidDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    confirmLabel: String = "确认连接",
    initialUuid: String? = null,
) {
    val app = LocalContext.current.applicationContext as DuLinkApplication
    val preferences by app.preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val profiles by app.preferences.uuidProfiles.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val audit = LocalInteractionAudit.current
    var uuid by rememberSaveable { mutableStateOf(initialUuid ?: "") }
    // 偏好异步加载：只有没有显式初值时才回填一次，避免覆盖用户已输入内容。
    var synced by remember { mutableStateOf(initialUuid != null) }
    LaunchedEffect(preferences.sppUuid) {
        if (!synced) { uuid = preferences.sppUuid; synced = true }
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var saveProfileMode by rememberSaveable { mutableStateOf(false) }
    var profileName by rememberSaveable { mutableStateOf("") }
    val uuidValid = parsedSppUuid(uuid) != null
    if (saveProfileMode) {
        // 命名子窗口：点"保存为配置"才弹出，确认后回到连接弹框。
        DlAlertDialog(
            title = "保存 UUID 配置",
            onDismiss = { saveProfileMode = false },
            confirmLabel = "保存",
            confirmEnabled = profileName.isNotBlank() && uuidValid,
            onConfirm = {
                scope.launch { runCatching { app.preferences.addUuidProfile(profileName, uuid) } }
                profileName = ""
                saveProfileMode = false
            },
            dismissLabel = "取消",
            text = {
                Text("保存当前 UUID，命名后可在列表一键选用。", style = DlType.Caption)
                DlCodeBlock(uuid.trim().uppercase())
                DlTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    placeholder = "例如：BES 产测通道",
                    singleLine = true,
                )
            },
        )
        return
    }
    DlAlertDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = confirmLabel,
        onConfirm = {
            val value = uuid.trim()
            if (parsedSppUuid(value) == null) {
                error = "请输入完整 UUID：xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
            } else {
                // 记住本次使用的 UUID；下次打开弹框与"连接配置"都从这里带出。
                scope.launch { runCatching { app.preferences.uuid(value) } }
                onConfirm(value)
            }
        },
        dismissLabel = "取消",
        text = {
            if (profiles.isNotEmpty()) {
                Text("已保存配置 · 点击选用", style = DlType.Caption)
                profiles.forEach { profile ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { audit("已保存 UUID 配置", profile.name); uuid = profile.uuid; error = null }
                            .heightIn(min = 44.dp).padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = DlType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(profile.uuid, style = DlType.MonoMicro, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (uuid.trim().equals(profile.uuid, ignoreCase = true)) {
                            Icon(CheckGlyph, "当前选择", Modifier.size(16.dp), tint = DlColor.Accent)
                            Spacer(Modifier.width(6.dp))
                        }
                        DlIconButton(
                            CloseGlyph,
                            "删除配置 ${profile.name}",
                            { scope.launch { runCatching { app.preferences.removeUuidProfile(profile.uuid) } } },
                            size = 30.dp,
                            iconSize = 14.dp,
                            tint = DlColor.TextTertiary,
                        )
                    }
                }
                DlDivider()
            }
            // 标签用普通小标题放在输入框上方，避免 OutlinedTextField 浮动标签压住内容。
            Text("RFCOMM 服务 UUID", style = DlType.Caption)
            DlTextField(
                value = uuid,
                onValueChange = { uuid = it; error = null },
                placeholder = StandardSppUuid,
                monospace = true,
                isError = error != null,
                supportingText = error,
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickAction("使用标准 1101") { uuid = StandardSppUuid; error = null }
                QuickAction("保存为配置", enabled = uuidValid) { saveProfileMode = true }
            }
        },
    )
}

@Composable
private fun QuickAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Text(
        label,
        style = DlType.Caption.copy(color = if (enabled) DlColor.Accent else DlColor.TextDisabled),
        modifier = Modifier.clip(RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, "SPP 配置 · $label", block = onClick)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}
