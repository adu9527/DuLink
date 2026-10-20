package com.dulink.feature.debug

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dulink.designsystem.*

/** UI 概要与底层错误分层，原文仍可查看、选择与复制。 */
@Composable
internal fun ConnectionErrorNotice(message: String, modifier: Modifier = Modifier) {
    var details by remember(message) { mutableStateOf(false) }
    val context = LocalContext.current
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(DlDimen.ControlCorner)).background(DlColor.ErrorSubtle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(AlertGlyph, null, Modifier.padding(top = 1.dp).size(15.dp), tint = DlColor.Error)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("连接异常", style = DlType.Meta.copy(color = DlColor.Error, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
            Text("请确认设备可连接后重试", style = DlType.Caption)
            Text(
                "查看详情",
                style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).clickable { details = true }.padding(vertical = 4.dp),
            )
        }
    }
    if (details) {
        DlAlertDialog(
            title = "连接错误详情",
            onDismiss = { details = false },
            confirmLabel = "复制原文",
            onConfirm = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("DuLink 连接错误", message))
            },
            dismissLabel = "关闭",
            text = {
                SelectionContainer {
                    Text(
                        message,
                        style = DlType.MonoSmall.copy(lineHeight = 17.sp),
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            },
        )
    }
}
