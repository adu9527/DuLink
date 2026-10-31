package com.dulink.designsystem

import androidx.compose.runtime.compositionLocalOf

/** 所有统一控件在业务动作之前记录语义名称，不能只记录触摸坐标。 */
val LocalInteractionAudit = compositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

fun auditedAction(audit: (String, String) -> Unit, label: String, action: String = "点击", block: () -> Unit): () -> Unit = {
    audit(label, action)
    block()
}
