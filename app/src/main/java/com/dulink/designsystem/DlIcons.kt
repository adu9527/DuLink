package com.dulink.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * DuLink 自有线性图标：24 画布、1.8 描边、圆头圆角。
 * 界面中的功能性图标统一取用这里，避免 Material filled 与自绘线性图标混用。
 */
private fun lineIcon(name: String, stroke: Float = 1.8f, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(path).toNodes(),
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = stroke,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

val BackGlyph by lazy { lineIcon("Back", stroke = 2.2f, path = "M15 5l-7 7 7 7") }
val AddGlyph by lazy { lineIcon("Add", stroke = 2.2f, path = "M12 5.5v13 M5.5 12h13") }
val HomeGlyph by lazy { lineIcon("Home", path = "M4 10.8L12 4l8 6.8v8.2a1 1 0 0 1-1 1h-4.6v-5.6H9.6V20H5a1 1 0 0 1-1-1z") }
val SettingsGlyph by lazy { lineIcon("Settings", path = "M4 7.5h8 M18 7.5h2 M4 16.5h2 M12 16.5h8 M15 5.2a2.3 2.3 0 1 1 0 4.6a2.3 2.3 0 0 1 0-4.6z M9 14.2a2.3 2.3 0 1 1 0 4.6a2.3 2.3 0 0 1 0-4.6z") }
val GearGlyph by lazy { lineIcon("Gear", stroke = 1.6f, path = "M19.4 15a1.7 1.7 0 0 0 .34 1.87l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.7 1.7 0 0 0-1.87-.34 1.7 1.7 0 0 0-1.03 1.56V21a2 2 0 1 1-4 0v-.09A1.7 1.7 0 0 0 8.9 19.3a1.7 1.7 0 0 0-1.87.34l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.7 1.7 0 0 0 .34-1.87 1.7 1.7 0 0 0-1.56-1.03H3a2 2 0 1 1 0-4h.09A1.7 1.7 0 0 0 4.7 8.9a1.7 1.7 0 0 0-.34-1.87l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.7 1.7 0 0 0 1.87.34H9.1a1.7 1.7 0 0 0 1.03-1.56V3a2 2 0 1 1 4 0v.09a1.7 1.7 0 0 0 1.03 1.56 1.7 1.7 0 0 0 1.87-.34l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.7 1.7 0 0 0-.34 1.87v.05a1.7 1.7 0 0 0 1.56 1.03H21a2 2 0 1 1 0 4h-.09a1.7 1.7 0 0 0-1.56 1.03z M12 15.1a3.1 3.1 0 1 0 0-6.2a3.1 3.1 0 0 0 0 6.2z") }
val ListGlyph by lazy { lineIcon("List", path = "M5.5 5h13a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z M8 10h8 M8 14h5") }
val SignalWavesGlyph by lazy { lineIcon("SignalWaves", stroke = 2.1f, path = "M12 12m-1.2 0a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0-2.4 0 M8.5 8.5a4.9 4.9 0 0 0 0 7 M15.5 8.5a4.9 4.9 0 0 1 0 7 M5.6 5.6a9 9 0 0 0 0 12.8 M18.4 5.6a9 9 0 0 1 0 12.8") }
val FolderGlyph by lazy { lineIcon("Folder", path = "M3.5 7.5c0-1.1.9-2 2-2h4l2 2h7c1.1 0 2 .9 2 2v8c0 1.1-.9 2-2 2h-13c-1.1 0-2-.9-2-2z") }
val LockGlyph by lazy { lineIcon("Lock", path = "M6.5 10.5h11a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 20v-8a1.5 1.5 0 0 1 1.5-1.5z M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0v3") }
val DocumentGlyph by lazy { lineIcon("Document", path = "M7 3.5h7l4 4V20a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4.5a1 1 0 0 1 1-1z M14 3.5V8h4 M8.8 12h6.4 M8.8 15.5h6.4") }
val SearchGlyph by lazy { lineIcon("Search", path = "M10.5 4.5a6 6 0 1 0 0 12a6 6 0 0 0 0-12z M15.3 15.3L20 20") }
val CloseGlyph by lazy { lineIcon("Close", path = "M6.5 6.5l11 11 M17.5 6.5l-11 11") }
val ChevronDownGlyph by lazy { lineIcon("ChevronDown", path = "M6 9.5l6 6 6-6") }
val ChevronUpGlyph by lazy { lineIcon("ChevronUp", path = "M6 14.5l6-6 6 6") }
val ChevronRightGlyph by lazy { lineIcon("ChevronRight", path = "M9.5 6l6 6-6 6") }
val RefreshGlyph by lazy { lineIcon("Refresh", path = "M20 11a8 8 0 1 1-2.35-5.65 M20 4.5V10h-5.5") }
val CopyGlyph by lazy { lineIcon("Copy", path = "M8.6 8.6h9.1a1.3 1.3 0 0 1 1.3 1.3v9.1a1.3 1.3 0 0 1-1.3 1.3H8.6a1.3 1.3 0 0 1-1.3-1.3v-9.1a1.3 1.3 0 0 1 1.3-1.3z M16.4 8.6V5.7a1.3 1.3 0 0 0-1.3-1.3H5.7a1.3 1.3 0 0 0-1.3 1.3v9.4a1.3 1.3 0 0 0 1.3 1.3h2.9") }
val SendGlyph by lazy { lineIcon("Send", path = "M4.5 11.5l15-7-6 15-2.6-6.4z M10.9 12.1L19.5 4.5") }
val PauseGlyph by lazy { lineIcon("Pause", path = "M9 5v14 M15 5v14") }
val PlayGlyph by lazy { lineIcon("Play", path = "M8.5 5.5l10 6.5-10 6.5z") }
val ClearGlyph by lazy { lineIcon("Clear", path = "M4 6.5h16 M9.5 6.5V3.5h5v3 M6.5 6.5l1 14h9l1-14 M10 10.5v6.5 M14 10.5v6.5") }
val CheckGlyph by lazy { lineIcon("Check", path = "M5 12.5l4.5 4.5L19 6.5") }
val InfoGlyph by lazy { lineIcon("Info", path = "M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16z M12 11v5.2 M12 7.8v.1") }
val AlertGlyph by lazy { lineIcon("Alert", path = "M12 4.2L21 20H3z M12 9.6v4.4 M12 17.1v.1") }
val ShieldGlyph by lazy { lineIcon("Shield", path = "M12 3.5l7.5 2.8v5.5c0 4.4-3.1 7.3-7.5 8.7-4.4-1.4-7.5-4.3-7.5-8.7V6.3z M9 12l2.2 2.2L15.5 10") }
val MoonGlyph by lazy { lineIcon("Moon", path = "M20 14.2A8.3 8.3 0 1 1 9.8 4a6.8 6.8 0 0 0 10.2 10.2z") }
val BluetoothGlyph by lazy { lineIcon("Bluetooth", path = "M7 7l10 10-5 4V3l5 4L7 17") }
val BluetoothLineGlyph by lazy { lineIcon("BluetoothLine", path = "M7 7l10 10-5 4V3l5 4L7 17") }
val TerminalGlyph by lazy { lineIcon("Terminal", path = "M5 4.5h14a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5z M7.5 9.5l3 2.8-3 2.8 M13 15.2h3.5") }
val FirmwareGlyph by lazy { lineIcon("Firmware", path = "M9 5H6a1 1 0 0 0-1 1v12a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1h-3 M12 8v7 M9 12l3 3 3-3 M9 2v3 M15 2v3 M9 19v3 M15 19v3 M2 9h3 M2 15h3 M19 9h3 M19 15h3") }
val LinkGlyph by lazy { lineIcon("Link", path = "M10.2 13.8a4.2 4.2 0 0 0 6 0l2.2-2.2a4.2 4.2 0 0 0-6-6L11 7 M13.8 10.2a4.2 4.2 0 0 0-6 0l-2.2 2.2a4.2 4.2 0 0 0 6 6L13 17") }
val SwapGlyph by lazy { lineIcon("Swap", path = "M4 8h13 M14 5l3 3-3 3 M20 16H7 M10 13l-3 3 3 3") }
val PowerGlyph by lazy { lineIcon("Power", path = "M12 3.5v8.5 M7.4 7a7 7 0 1 0 9.2 0") }
val DownloadGlyph by lazy { lineIcon("Download", path = "M12 3.5v11 M8 10l4 4 4-4 M5 19.5h14") }
val ClipboardGlyph by lazy { lineIcon("Clipboard", path = "M9 4.2h6v3H9z M7 5.2H5.6A1.6 1.6 0 0 0 4 6.8v12.6A1.6 1.6 0 0 0 5.6 21h12.8a1.6 1.6 0 0 0 1.6-1.6V6.8a1.6 1.6 0 0 0-1.6-1.6H17 M8 12h8 M8 16h5") }
val HistoryGlyph by lazy { lineIcon("History", path = "M4.5 9A8 8 0 1 1 4 12 M4.5 4.5V9H9 M12 8v4.5l3 2") }
val EditGlyph by lazy { lineIcon("Edit", path = "M5 19l1-4L16.5 4.5a2.1 2.1 0 0 1 3 3L9 18l-4 1z M14.5 6.5l3 3") }
val UploadGlyph by lazy { lineIcon("Upload", path = "M12 15V4.5 M8 8.5l4-4 4 4 M5 19.5h14") }
val EyeGlyph by lazy { lineIcon("Eye", path = "M2.8 12S6.2 5.8 12 5.8 21.2 12 21.2 12 17.8 18.2 12 18.2 2.8 12 2.8 12z M12 9.3a2.7 2.7 0 1 0 0 5.4a2.7 2.7 0 0 0 0-5.4z") }
val BookmarkGlyph by lazy { lineIcon("Bookmark", path = "M6.5 4.5h11a1 1 0 0 1 1 1V21l-6.5-4L5.5 21V5.5a1 1 0 0 1 1-1z") }
