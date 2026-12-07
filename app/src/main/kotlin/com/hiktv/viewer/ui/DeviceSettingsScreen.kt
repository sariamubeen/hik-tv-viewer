package com.hiktv.viewer.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.hiktv.viewer.data.Device
import com.hiktv.viewer.data.GridQuality
import com.hiktv.viewer.ui.screensaver.ScreensaverTestActivity

private val IDLE_TIMEOUT_OPTIONS = listOf(0, 5, 10, 20) // minutes; 0 = off

/**
 * Reached from the grid's Menu key. Credentials are entered once and never
 * re-prompted automatically - Sign out is the one deliberate way back to the
 * scan/login flow, and it wipes the saved credentials.
 */
@Composable
fun DeviceSettingsScreen(
    device: Device,
    onEditChannels: () -> Unit,
    onAddDevice: () -> Unit,
    onSignOut: () -> Unit,
    onGridQualityChanged: (GridQuality) -> Unit,
    onIdleTimeoutChanged: (Int) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Device settings",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = device.model.ifBlank { "Hikvision device" } + " · ${device.host}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(8.dp))

            Button(onClick = onEditChannels, modifier = Modifier.fillMaxWidth()) {
                Text("Edit cameras")
            }
            Button(
                onClick = {
                    onGridQualityChanged(
                        if (device.gridQuality == GridQuality.High) GridQuality.Low else GridQuality.High,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Grid quality: ${device.gridQuality.name}" +
                        if (device.gridQuality == GridQuality.High) " (main stream, sharper)" else " (substream, lighter)",
                )
            }
            Button(onClick = onAddDevice, modifier = Modifier.fillMaxWidth()) {
                Text("Add another device")
            }
            Button(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                Text("Sign out (forget this device)")
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Screensaver",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Show live cameras instead of the TV's screensaver when idle.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IDLE_TIMEOUT_OPTIONS.forEach { minutes ->
                    Button(
                        onClick = { onIdleTimeoutChanged(minutes) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (minutes == 0) "Off" else "${minutes}m",
                            fontWeight = if (device.idleTimeoutMinutes == minutes) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(context, ScreensaverTestActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Preview screensaver")
            }
            Button(
                onClick = {
                    val intent = Intent(Settings.ACTION_DREAM_SETTINGS)
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        // Some TV builds (ATV 12+/Google TV, this TCL likely
                        // among them) have no Settings UI for 3rd-party
                        // screensavers at all - the in-app idle timer above is
                        // the fallback that always works on those.
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Set as system screensaver (opens TV Settings)")
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Video playback uses libVLC (LGPL-2.1 / GPL). " +
                    "See THIRD-PARTY-LICENSES.md in the project repository.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
