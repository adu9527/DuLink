package com.dulink.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.dulink.BuildConfig
import com.dulink.R
import com.dulink.core.data.ConnectionRepository
import com.dulink.designsystem.*
import com.dulink.feature.home.*
import kotlinx.serialization.Serializable

@Serializable
private data object Root : NavKey
@Serializable
private data object Scan : NavKey
@Serializable
private data object Ble : NavKey
@Serializable
private data object Spp : NavKey

@Composable
fun DuLinkApp(repository: ConnectionRepository) {
    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(repository))
    val connection by homeViewModel.connection.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(Root)
    var settingsSelected by rememberSaveable { mutableStateOf(false) }
    var otaVisible by rememberSaveable { mutableStateOf(false) }
    var deviceNameVisible by rememberSaveable { mutableStateOf(false) }
    var connectionActionsVisible by rememberSaveable { mutableStateOf(false) }
    val openScan = { backStack.add(Scan); Unit }

    Surface(Modifier.fillMaxSize(), color = DlColor.Page) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Box(Modifier.weight(1f)) {
                NavDisplay(
                    backStack = backStack,
                    onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
                    entryProvider = entryProvider {
                        entry<Root> {
                            if (settingsSelected) {
                                SettingsScreen()
                            } else {
                                HomeScreen(
                                    connection = connection,
                                    onScan = openScan,
                                    onConnectionActions = { connectionActionsVisible = true },
                                    onDeviceName = { deviceNameVisible = true },
                                    onFeature = { feature ->
                                        when (feature) {
                                            HomeFeature.Ota -> otaVisible = true
                                            HomeFeature.Ble -> backStack.add(Ble)
                                            HomeFeature.Spp -> backStack.add(Spp)
                                        }
                                    },
                                )
                            }
                        }
                        entry<Scan> {
                            FeaturePage(R.string.select_device, { backStack.removeLastOrNull() }) {
                                Text(stringResource(R.string.ble_devices), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.classic_devices), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.scan_pending))
                            }
                        }
                        entry<Ble> {
                            FeaturePage(R.string.ble, { backStack.removeLastOrNull() }) {
                                Text(stringResource(R.string.ble_pending))
                                Button(onClick = openScan) { Text(stringResource(R.string.choose_device)) }
                            }
                        }
                        entry<Spp> {
                            FeaturePage(R.string.spp, { backStack.removeLastOrNull() }) {
                                Text(stringResource(R.string.spp_pending))
                                Button(onClick = openScan) { Text(stringResource(R.string.choose_device)) }
                            }
                        }
                    },
                )
            }
            if (backStack.lastOrNull() == Root) {
                BottomBar(settingsSelected) { settingsSelected = it }
            } else {
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
    if (connectionActionsVisible) {
        AlertDialog(
            onDismissRequest = { connectionActionsVisible = false },
            title = { Text(stringResource(R.string.connection_actions)) },
            text = {
                Column {
                    TextButton(onClick = { connectionActionsVisible = false; openScan() }) {
                        Text(stringResource(R.string.switch_device))
                    }
                    // 平台连接尚未接入；不提供伪造状态的断开动作。
                    TextButton(onClick = {}, enabled = false) { Text(stringResource(R.string.disconnect)) }
                }
            },
            confirmButton = { TextButton(onClick = { connectionActionsVisible = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (otaVisible) {
        AlertDialog(
            onDismissRequest = { otaVisible = false },
            title = { Text(stringResource(R.string.ota)) },
            text = { Text(stringResource(R.string.ota_notice)) },
            confirmButton = { TextButton(onClick = { otaVisible = false }) { Text(stringResource(R.string.understood)) } },
        )
    }
    if (deviceNameVisible) {
        AlertDialog(
            onDismissRequest = { deviceNameVisible = false },
            title = { Text(stringResource(R.string.device_name)) },
            text = { Text(connection.selectedEndpoint?.displayName ?: connection.selectedEndpoint?.address.orEmpty()) },
            confirmButton = { TextButton(onClick = { deviceNameVisible = false }) { Text(stringResource(R.string.understood)) } },
        )
    }
}

@Composable
private fun BottomBar(settingsSelected: Boolean, onSelect: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().background(DlColor.Card).windowInsetsPadding(WindowInsets.navigationBars)) {
        HorizontalDivider(thickness = .5.dp, color = DlColor.Divider)
        Row(Modifier.fillMaxWidth().height(DlDimen.NavHeight)) {
            listOf(false, true).forEach { settings ->
                val color = if (settingsSelected == settings) DlColor.Accent else DlColor.TextDisabled
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { onSelect(settings) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (settings) Icons.Default.Settings else Icons.Default.Home, null, tint = color, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(if (settings) R.string.settings else R.string.home), style = DlType.NavLabel.copy(color = color))
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_body))
        Text(stringResource(R.string.version, BuildConfig.VERSION_NAME))
    }
}

@Composable
private fun FeaturePage(title: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
}
