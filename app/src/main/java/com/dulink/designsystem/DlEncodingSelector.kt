package com.dulink.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dulink.core.model.InputEncoding

/** 无描边分段控件：浅底容器、强调色选中项、等宽标签，最小高度 40dp。 */
@Composable
fun DlEncodingSelector(
    value: InputEncoding,
    onSelect: (InputEncoding) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    DlSegmented(
        options = listOf("HEX", "ASCII", "UTF-8"),
        selectedIndex = value.ordinal,
        onSelect = { onSelect(InputEncoding.entries[it]) },
        modifier = modifier,
        enabled = enabled,
        height = 40.dp,
    )
}
