package com.hiktv.viewer

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import com.hiktv.viewer.ui.ActiveVideoTracker
import com.hiktv.viewer.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            App()

            // Hold the screen on only while genuinely showing live video, not
            // for the whole time the app is open - a settings/credentials
            // screen should still let the TV idle normally. Without this, the
            // TV's own screensaver takes over mid-viewing: passive camera
            // watching produces no D-pad input for the system to see as
            // activity.
            val isPlaying = ActiveVideoTracker.isPlaying
            SideEffect {
                if (isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }
}
