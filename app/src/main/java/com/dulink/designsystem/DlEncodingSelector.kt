package com.dulink.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dulink.core.model.InputEncoding

/** iOS 分段控件：HEX / ASCII / UTF-8，默认 36dp，可在输入面板中收紧。 */
@Composable
fun DlEncodingSelector(
    value: InputEncoding,
    onSelect: (InputEncoding) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 36.dp,
) {
    DlSegmented(
        options = listOf("HEX", "ASCII", "UTF-8"),
        selectedIndex = value.ordinal,
        onSelect = { onSelect(InputEncoding.entries[it]) },
        modifier = modifier,
        enabled = enabled,
        height = height,
    )
}
