@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wifiscope.app.R
import com.wifiscope.app.core.Permissions
import com.wifiscope.app.data.WifiRepository
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.WifiState
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.connection.ConnectionSheet
import com.wifiscope.app.ui.devices.DevicesScreen
import com.wifiscope.app.ui.analysis.AnalyzerScreen
import com.wifiscope.app.ui.ap.ApDetailSheet
import com.wifiscope.app.ui.ap.ApListScreen
import com.wifiscope.app.ui.channel.ChannelScreen
import com.wifiscope.app.ui.settings.SettingsScreen
import com.wifiscope.app.ui.signal.SignalScreen
import kotlinx.coroutines.launch

/** Bottom navigation destinations. */
enum class Destination(val labelRes: Int, val icon: ImageVector) {
    APS(R.string.tab_aps, Icons.Filled.Router),
    CHANNEL(R.string.tab_channel, Icons.Filled.BarChart),
    SIGNAL(R.string.tab_signal, Icons.Filled.ShowChart),
    ANALYSIS(R.string.tab_analysis, Icons.Filled.Speed),
    DEVICES(R.string.tab_devices, Icons.Filled.Devices),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings),
}

@Composable
fun WiFiScopeRoot(viewModel: MainViewModel, state: UiState) {
    var destinationKey by rememberSaveable { mutableStateOf(Destination.APS.name) }
    val destination = remember(destinationKey) {
        Destination.entries.firstOrNull { it.name == destinationKey } ?: Destination.APS
    }

    // Keeps each tab's rememberSaveable state (band, scroll position) while another tab is shown.
    val tabStates = rememberSaveableStateHolder()

    var selectedAp by remember { mutableStateOf<AccessPoint?>(null) }
    var showConnection by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    // Effects outlive a language switch, so they must read the latest localized context.
    val currentContext by rememberUpdatedState(context)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionsResult()
        // Denied without a rationale means Android will not show the dialog again.
        val activity = context.findActivity()
        val missing = activity?.let { Permissions.missingForScan(it) }.orEmpty()
        if (activity != null && missing.isNotEmpty() &&
            missing.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        ) {
            scope.launch {
                val choice = snackbarHostState.showSnackbar(
                    message = currentContext.getString(R.string.notice_permission_denied_settings),
                    actionLabel = currentContext.getString(R.string.action_open_app_settings),
                    duration = SnackbarDuration.Long,
                )
                if (choice == SnackbarResult.ActionPerformed) {
                    runCatching { activity.startActivity(WifiRepository.appSettingsIntent(activity)) }
                }
            }
        }
    }

    // First launch: ask straight away instead of showing an empty list.
    LaunchedEffect(Unit) {
        if (!settings.seenIntro) {
            viewModel.updateSettings { it.copy(seenIntro = true) }
            if (!state.permissions.canScan) viewModel.requestPermissions()
        }
    }

    // The nonce lives in the view model, so remember which one was handled across recreation.
    var handledPromptNonce by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state.permissionPromptNonce) {
        val prompt = state.permissionPromptNonce > handledPromptNonce
        handledPromptNonce = state.permissionPromptNonce
        if (prompt) {
            permissionLauncher.launch(Permissions.requiredPermissions().toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                // Launched: showSnackbar() suspends until dismissal and would hold back share sheets.
                is AppEvent.Toast -> scope.launch {
                    snackbarHostState.showSnackbar(
                        currentContext.getString(event.resId, *event.args.toTypedArray()),
                    )
                }

                is AppEvent.Share -> {
                    val chooser = Intent.createChooser(event.intent, currentContext.getString(event.titleRes))
                    runCatching { currentContext.startActivity(chooser) }.onFailure {
                        snackbarHostState.showSnackbar(currentContext.getString(R.string.toast_no_app))
                    }
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onForeground()
                Lifecycle.Event.ON_STOP -> viewModel.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    KeepScreenOn(enabled = settings.keepScreenOn)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // Material 3's TopAppBar has no subtitle slot, so the connection line is
                    // stacked inside the title column.
                    Column {
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = connectionSubtitle(state),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showConnection = true }) {
                        Icon(Icons.Filled.Wifi, contentDescription = stringResource(R.string.action_connection))
                    }
                    IconButton(
                        onClick = {
                            if (settings.autoScan) {
                                viewModel.updateSettings { it.copy(autoScan = false) }
                            } else {
                                viewModel.updateSettings { it.copy(autoScan = true) }
                                viewModel.scanNow()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (settings.autoScan) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(
                                if (settings.autoScan) R.string.action_pause_autoscan else R.string.action_resume_autoscan,
                            ),
                        )
                    }
                    Box {
                        IconButton(onClick = { exportMenuOpen = true }) {
                            Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.action_export))
                        }
                        DropdownMenu(expanded = exportMenuOpen, onDismissRequest = { exportMenuOpen = false }) {
                            Destination.entries.forEach { target ->
                                if (target == destination) {
                                    // The analysis report only exists as JSON.
                                    if (target != Destination.ANALYSIS) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.export_csv)) },
                                            onClick = {
                                                exportMenuOpen = false
                                                exportCurrent(viewModel, target, asJson = false)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.export_json)) },
                                        onClick = {
                                            exportMenuOpen = false
                                            exportCurrent(viewModel, target, asJson = true)
                                        },
                                    )
                                }
                            }
                            if (destination != Destination.APS && destination != Destination.ANALYSIS && destination != Destination.DEVICES) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.export_access_points)) },
                                    onClick = {
                                        exportMenuOpen = false
                                        viewModel.exportAccessPoints(asJson = false)
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { target ->
                    NavigationBarItem(
                        selected = target == destination,
                        onClick = { destinationKey = target.name },
                        icon = { Icon(target.icon, contentDescription = stringResource(target.labelRes)) },
                        label = { Text(stringResource(target.labelRes), style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        // Edge-to-edge windows are not resized for the keyboard, so pad for it here.
        Box(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding().fillMaxSize()) {
            tabStates.SaveableStateProvider(destination.name) { when (destination) {
                Destination.APS -> ApListScreen(
                    state = state,
                    onSelectAp = { selectedAp = it },
                    onScan = { viewModel.scanNow() },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onOpenPermissions = { viewModel.requestPermissions() },
                )

                Destination.CHANNEL -> ChannelScreen(
                    state = state,
                    onSelectAp = { selectedAp = it },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                )

                Destination.SIGNAL -> SignalScreen(
                    state = state,
                    onToggleSeries = { viewModel.toggleSelectedBssid(it) },
                    onSelectOnly = { viewModel.selectOnly(it) },
                    onClearSeries = { viewModel.clearSelection() },
                    onSelectAp = { selectedAp = it },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                )

                Destination.ANALYSIS -> AnalyzerScreen(
                    state = state,
                    onSelectAp = { selectedAp = it },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onScan = { viewModel.scanNow() },
                )

                Destination.DEVICES -> DevicesScreen(
                    state = state,
                    onScan = { viewModel.startDeviceScan() },
                    onCancel = { viewModel.cancelDeviceScan() },
                    onExport = { asJson -> viewModel.exportDevices(asJson) },
                    onRename = { key, name -> viewModel.renameDevice(key, name) },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                )

                Destination.SETTINGS -> SettingsScreen(
                    state = state,
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onImportOui = { viewModel.importOui(it) },
                    onClearOui = { viewModel.clearImportedOui() },
                    onClearHistory = { viewModel.clearHistory() },
                    onResetSettings = { viewModel.resetSettings() },
                    onOpenConnection = { showConnection = true },
                    onRequestPermissions = { viewModel.requestPermissions() },
                    onScanNow = { viewModel.scanNow() },
                )
            } }
        }
    }

    selectedAp?.let { picked ->
        // Follow the latest scan; fall back to the tapped entry once the network is gone.
        val ap = state.accessPoints.firstOrNull {
            it.bssid == picked.bssid && it.frequencyMHz == picked.frequencyMHz
        } ?: picked
        ApDetailSheet(
            accessPoint = ap,
            state = state,
            onDismiss = { selectedAp = null },
        )
    }

    if (showConnection) {
        ConnectionSheet(state = state, onDismiss = { showConnection = false })
    }
}

@Composable
private fun connectionSubtitle(state: UiState): String {
    val connection = state.connection
    return when {
        !connection.connected -> stringResource(R.string.subtitle_disconnected)
        else -> {
            val ssid = connection.ssid ?: stringResource(R.string.unknown_ssid)
            val rssi = connection.rssi?.let { " $it dBm" } ?: ""
            val speed = connection.rxLinkSpeedMbps?.let { " · $it Mbps" } ?: ""
            "$ssid$rssi$speed"
        }
    }
}

private fun exportCurrent(viewModel: MainViewModel, destination: Destination, asJson: Boolean) {
    when (destination) {
        Destination.APS, Destination.CHANNEL, Destination.SIGNAL -> viewModel.exportAccessPoints(asJson)
        Destination.ANALYSIS -> viewModel.exportAnalysis(asJson)
        Destination.DEVICES -> viewModel.exportDevices(asJson)
        Destination.SETTINGS -> viewModel.exportAccessPoints(asJson)
    }
}

/** Keeps the display on while scanning (site surveys need a live screen). */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = (view.context as? android.app.Activity)?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** Reusable "scanning is blocked" banner shown at the top of the data screens. */
@Composable
fun ScanBlockedBanner(state: UiState, onGrant: () -> Unit, onOpenWifi: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val wifiEnabled = state.capabilities?.let { it.wifiState == WifiState.ENABLED } ?: true
    val reason = ApFiltering.blockedReason(state.permissions, wifiEnabled) ?: return
    val (text, actionLabel, action) = when (reason) {
        ApFiltering.BlockedReason.WIFI_OFF -> Triple(
            stringResource(R.string.notice_wifi_off),
            stringResource(R.string.action_open_wifi_settings),
            onOpenWifi,
        )

        ApFiltering.BlockedReason.PERMISSION -> {
            val names = state.permissions.missingForScan.map { permission ->
                stringResource(
                    if (permission == Permissions.NEARBY_WIFI) R.string.perm_nearby_wifi else R.string.perm_fine_location,
                )
            }
            Triple(
                stringResource(R.string.notice_permission_missing_named, names.joinToString(" / ")),
                stringResource(R.string.action_grant_permissions),
                onGrant,
            )
        }

        ApFiltering.BlockedReason.LOCATION_SERVICE -> Triple(
            stringResource(R.string.notice_location_off),
            stringResource(R.string.action_open_location_settings),
            { runCatching { context.startActivity(WifiRepository.locationSettingsIntent()) }; Unit },
        )
    }
    NoticeCard(text = text, tone = Tone.WARNING, modifier = modifier, actionLabel = actionLabel, onAction = action)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
