package com.dulink.designsystem

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

val BluetoothGlyph: ImageVector by lazy {
    ImageVector.Builder("Bluetooth", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(
                "M17.71 7.71L12 2h-1v7.59L6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 " +
                    "11 14.41V22h1l5.71-5.71-4.3-4.29 4.3-4.29zM13 5.83l1.88 1.88L13 9.59V5.83z" +
                    "m1.88 10.46L13 18.17v-3.76l1.88 1.88z",
            ).toNodes(),
            fill = SolidColor(DlColor.TextPrimary),
        ).build()
}
