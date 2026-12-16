package com.dulink.designsystem

import org.junit.Assert.assertTrue
import org.junit.Test

class IconPathTest {
    @Test fun allIconsBuildValidVectors() {
        val icons = listOf(
            BackGlyph, AddGlyph, HomeGlyph, SettingsGlyph, GearGlyph, ListGlyph, SignalWavesGlyph,
            FolderGlyph, LockGlyph, DocumentGlyph, SearchGlyph, CloseGlyph, ChevronDownGlyph,
            ChevronUpGlyph, ChevronRightGlyph, RefreshGlyph, CopyGlyph, SendGlyph, PauseGlyph,
            PlayGlyph, ClearGlyph, CheckGlyph, InfoGlyph, AlertGlyph, ShieldGlyph, MoonGlyph,
            BluetoothGlyph, BluetoothLineGlyph, TerminalGlyph, FirmwareGlyph, LinkGlyph, SwapGlyph,
            PowerGlyph, DownloadGlyph, ClipboardGlyph, HistoryGlyph, EditGlyph, UploadGlyph,
            EyeGlyph, BookmarkGlyph,
        )
        icons.forEach { icon ->
            assertTrue(icon.defaultWidth.value > 0f)
            assertTrue(icon.defaultHeight.value > 0f)
            assertTrue(icon.root.size > 0)
        }
    }
}
