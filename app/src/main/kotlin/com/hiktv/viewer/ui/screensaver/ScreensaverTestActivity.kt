package com.hiktv.viewer.ui.screensaver

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import com.hiktv.viewer.data.SecureStore
import com.hiktv.viewer.ui.theme.HikTvTheme

/**
 * Dev-loop preview of the screensaver, and the target of the "Preview
 * screensaver" button in DeviceSettingsScreen. Exists because
 * BIND_DREAM_SERVICE is system-only - an app cannot start its own
 * CameraDreamService, and `adb shell cmd dreams start-dreaming` needs a
 * userdebug/eng build (DreamShellCommand.enforceCallerIsRoot() rejects the
 * plain `shell` uid on retail hardware). This runs the identical
 * ScreensaverContent composable in an ordinary launchable Activity instead, so
 * `adb shell am start -n com.hiktv.viewer/.ui.screensaver.ScreensaverTestActivity`
 * validates rendering, cycling, and error-advance with no secure-settings
 * changes needed. Deliberately not LEANBACK_LAUNCHER in the manifest - it
 * should not appear as a second tile on the TV home screen.
 */
class ScreensaverTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val device = SecureStore(this).load().selected
        setContent {
            HikTvTheme {
                if (device != null) {
                    ScreensaverContent(device = device, onExit = { finish() })
                } else {
                    LaunchedEffect(Unit) { finish() }
                }
            }
        }
    }
}
