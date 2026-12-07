package com.hiktv.viewer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import com.hiktv.viewer.data.Channel
import com.hiktv.viewer.data.Device
import com.hiktv.viewer.data.DiscoveredDevice
import com.hiktv.viewer.data.HikClient
import com.hiktv.viewer.data.SecureStore
import com.hiktv.viewer.ui.screensaver.ScreensaverContent
import com.hiktv.viewer.ui.theme.HikTvTheme
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay

private sealed interface Screen {
    data object DevicePicker : Screen
    data class Credentials(val prefill: DiscoveredDevice?) : Screen
    data class ChannelPicker(val device: Device, val channels: List<Channel>) : Screen
    data object Grid : Screen
    data class Live(val channelId: Int) : Screen
    data object DeviceSettings : Screen
    data object Screensaver : Screen
}

@Composable
fun App() {
    val context = LocalContext.current
    val store = remember { SecureStore(context) }
    var storeState by remember { mutableStateOf(store.load()) }
    val device = storeState.selected

    var screen: Screen by remember {
        mutableStateOf(
            if (device != null && device.channels.isNotEmpty()) Screen.Grid else Screen.DevicePicker,
        )
    }

    // A tile can only be clicked while focused, so this is already correct by
    // the time the grid opens a camera - restoring focus to the channel just
    // viewed needs no extra plumbing through screen transitions.
    var lastFocusedChannelId by remember { mutableStateOf<Int?>(null) }

    val client = remember(device?.id, device?.username, device?.password) {
        device?.let { HikClient.newOkHttp(it) }
    }

    // Per-channel true display aspect, learned once from libVLC's SAR-aware
    // track info and shared between Grid and Live so both frame a camera
    // identically regardless of which one measured it first. Reset when the
    // active device changes - channel ids aren't unique across devices.
    val aspectByChannel = remember(device?.id) { mutableStateMapOf<Int, Float>() }

    // In-app idle screensaver: any key event anywhere in the app resets the
    // clock (onPreviewKeyEvent tunnels from this ancestor down to whichever
    // screen currently holds focus, without consuming the event). The timer
    // itself is armed only while sitting on the grid - not mid-credential
    // entry or channel picking - and disabled entirely at idleTimeoutMinutes=0.
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(screen, lastInteraction, device?.idleTimeoutMinutes) {
        val idleMinutes = device?.idleTimeoutMinutes ?: 0
        if (screen == Screen.Grid && idleMinutes > 0) {
            delay(idleMinutes * 60_000L)
            screen = Screen.Screensaver
        }
    }

    HikTvTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent {
                    lastInteraction = System.currentTimeMillis()
                    false
                },
        ) {
        when (val s = screen) {
            Screen.DevicePicker -> DevicePickerScreen(
                onSelect = { discovered -> screen = Screen.Credentials(discovered) },
                onManualEntry = { screen = Screen.Credentials(null) },
                onBack = if (device != null) ({ screen = Screen.Grid }) else null,
            )

            is Screen.Credentials -> CredentialsScreen(
                prefill = s.prefill,
                onConnected = { connectedDevice, channels ->
                    screen = Screen.ChannelPicker(connectedDevice, channels)
                },
                onBack = { screen = if (device != null) Screen.Grid else Screen.DevicePicker },
            )

            is Screen.ChannelPicker -> ChannelPickerScreen(
                channels = s.channels,
                onConfirm = { selectedChannels ->
                    val finalDevice = s.device.copy(channels = selectedChannels.toPersistentList())
                    store.saveDevice(finalDevice)
                    storeState = store.load()
                    lastFocusedChannelId = null
                    screen = Screen.Grid
                },
                onBack = { screen = Screen.DevicePicker },
            )

            Screen.Grid -> {
                val d = device
                if (d == null || client == null) {
                    screen = Screen.DevicePicker
                } else {
                    GridScreen(
                        device = d,
                        client = client,
                        initialFocusedChannelId = lastFocusedChannelId,
                        aspectByChannel = aspectByChannel,
                        onPickChannel = { channelId -> screen = Screen.Live(channelId) },
                        onFocusedChannelChanged = { id -> lastFocusedChannelId = id },
                        onOpenSettings = { screen = Screen.DeviceSettings },
                    )
                }
            }

            is Screen.Live -> {
                val d = device
                if (d == null || client == null) {
                    screen = Screen.DevicePicker
                } else {
                    LiveScreen(
                        device = d,
                        client = client,
                        initialChannelId = s.channelId,
                        aspectByChannel = aspectByChannel,
                        onClose = { screen = Screen.Grid },
                    )
                }
            }

            Screen.DeviceSettings -> {
                val d = device
                if (d == null) {
                    screen = Screen.DevicePicker
                } else {
                    DeviceSettingsScreen(
                        device = d,
                        onEditChannels = { screen = Screen.ChannelPicker(d, d.channels) },
                        onAddDevice = { screen = Screen.DevicePicker },
                        onSignOut = {
                            store.clear()
                            storeState = store.load()
                            screen = Screen.DevicePicker
                        },
                        onGridQualityChanged = { quality ->
                            val updated = d.copy(gridQuality = quality)
                            store.saveDevice(updated, selectAsCurrent = true)
                            storeState = store.load()
                        },
                        onIdleTimeoutChanged = { minutes ->
                            val updated = d.copy(idleTimeoutMinutes = minutes)
                            store.saveDevice(updated, selectAsCurrent = true)
                            storeState = store.load()
                        },
                        onBack = { screen = Screen.Grid },
                    )
                }
            }

            Screen.Screensaver -> {
                val d = device
                if (d == null) {
                    screen = Screen.DevicePicker
                } else {
                    val exit = {
                        lastInteraction = System.currentTimeMillis()
                        screen = Screen.Grid
                    }
                    // Required in addition to ScreensaverContent's own
                    // onKeyEvent handling: the system special-cases the Back
                    // button into the OnBackPressedDispatcher before it ever
                    // becomes a normal KeyEvent, so it never reaches
                    // Modifier.onKeyEvent at all - the exact bug already fixed
                    // once for LiveScreen's Back handling. Without this,
                    // finding no registered callback, Back falls through to
                    // finishing MainActivity instead of returning to the grid.
                    BackHandler(onBack = exit)
                    ScreensaverContent(device = d, onExit = exit)
                }
            }
        }
        }
    }
}
