package com.hiktv.viewer.ui.screensaver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.Text
import com.hiktv.viewer.data.SecureStore
import com.hiktv.viewer.ui.theme.HikTvTheme

/**
 * The system screensaver (Daydream). Registered in the manifest with
 * android:permission="android.permission.BIND_DREAM_SERVICE" (mandatory at
 * API 21+) and a `<meta-data android:name="android.service.dream">` pointing
 * at res/xml/dream_info.xml.
 *
 * [dreaming] is the load-bearing piece, not decoration: it is read inside the
 * composable passed to [setContent], so flipping it false in
 * [onDreamingStopped] makes the composable stop emitting [ScreensaverContent]
 * (and therefore VlcPlayer) *before* super.onDreamingStopped() runs. AOSP's
 * DreamService.detach() guarantees onDreamingStopped() completes before the
 * window is torn down, so this gives stop() -> detachViews() -> release() a
 * synchronous, in-order run while the surface is still valid - relying on
 * onDestroy()/DreamServiceCompat's DESTROYED transition alone would leave a
 * window where the surface is already gone but VLC is still decoding into it,
 * the exact use-after-free ordering hazard VlcPlayer's own doc comment
 * records having already hit once on the plain Back-button path.
 */
class CameraDreamService : DreamServiceCompat() {

    private var dreaming by mutableStateOf(false)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isFullscreen = true
        isScreenBright = true
        // Any input dismisses the dream at the system level; no in-content
        // input handling is needed for v1 (channel switching, if ever added,
        // would need isInteractive = true and a manual wakeUp() on Back).
        isInteractive = false

        val device = SecureStore(applicationContext).load().selected

        setContent {
            HikTvTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    when {
                        device == null -> Text(
                            text = "Set up Hik TV Viewer to show cameras here.",
                            color = Color(0xFF6C7086),
                            modifier = Modifier.align(Alignment.Center),
                        )
                        dreaming -> ScreensaverContent(device = device)
                        // Between onAttachedToWindow and onDreamingStarted:
                        // keep the window black rather than flash content that
                        // is about to be torn straight back down.
                        else -> Unit
                    }
                }
            }
        }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        dreaming = true
    }

    override fun onDreamingStopped() {
        dreaming = false
        super.onDreamingStopped()
    }
}
