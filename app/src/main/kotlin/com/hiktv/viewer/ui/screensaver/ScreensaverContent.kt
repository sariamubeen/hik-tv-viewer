package com.hiktv.viewer.ui.screensaver

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.tv.material3.Text
import com.hiktv.viewer.data.Device
import com.hiktv.viewer.ui.VlcPlayer
import kotlinx.coroutines.delay

private const val DEFAULT_DWELL_MS = 25_000L
private const val ERROR_BACKOFF_MS = 60_000L

// Deeper jitter buffer than the interactive-viewing default (150ms): this
// plays unattended for hours, where a little extra latency is free and a
// dropped/late RTP packet causing a visible stall is not.
private const val SCREENSAVER_NETWORK_CACHING_MS = 500

/**
 * The single composable shared by the system screensaver ([CameraDreamService]),
 * the dev-loop preview ([ScreensaverTestActivity]), and the in-app idle route
 * in App.kt. Cycles one channel at a time, full-screen, always muted, on the
 * substream:
 *  - Burn-in avoidance is the actual purpose of a screensaver - a static grid
 *    with fixed tile borders would be the worst possible thing to leave up
 *    for hours on an OLED panel, so this deliberately does not reuse GridScreen.
 *  - One decoder instance instead of N, which may matter if the grid is still
 *    holding decoders behind this (see the lifecycle gate in VlcPlayer).
 *  - Main-stream resolution buys nothing for unattended overnight viewing.
 *
 * Does not fall back to the snapshot poller on video failure - unattended
 * digest-authenticated HTTP polling for hours is the wrong trade on a fallback
 * path nobody is looking at; a failed channel is simply skipped.
 *
 * [onExit] fires on any key press: pass a real callback for the two in-app
 * hosts (return to the grid / finish the activity). Pass null for the dream
 * itself - `isInteractive = false` there means the system already intercepts
 * input before it reaches this composable, so there is nothing to wire up.
 */
@Composable
fun ScreensaverContent(
    device: Device,
    dwellMs: Long = DEFAULT_DWELL_MS,
    onExit: (() -> Unit)? = null,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    // Order, don't exclude: Channel.online is a possibly-hours-old ISAPI
    // snapshot persisted by SecureStore, not a reliable filter - a channel
    // that has actually come back online would otherwise never be shown.
    val cycle = remember(device.channels) { device.channels.sortedByDescending { it.online } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp && onExit != null) {
                    onExit()
                    true
                } else {
                    false
                }
            },
    ) {
        if (cycle.isEmpty()) {
            Text(
                text = "Set up Hik TV Viewer to show cameras here.",
                color = Color(0xFF6C7086),
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            var index by remember { mutableIntStateOf(0) }
            var consecutiveFailures by remember { mutableIntStateOf(0) }
            // Backing off fully suppresses VlcPlayer below, not just the
            // advance timer - otherwise each error during the "wait" would
            // itself re-trigger onError and race the backoff delay, which
            // could never elapse on a DVR that's actually down.
            var backingOff by remember { mutableStateOf(false) }
            val channel = cycle[index % cycle.size]

            LaunchedEffect(index, backingOff) {
                if (backingOff) {
                    // A full pass failed - the DVR may be down or overloaded;
                    // back off instead of hammering it once per dwell period.
                    delay(ERROR_BACKOFF_MS)
                    consecutiveFailures = 0
                    backingOff = false
                } else {
                    delay(dwellMs)
                    // Reached the end of a dwell period without erroring -
                    // this channel is healthy, so it shouldn't count towards
                    // a future backoff decision.
                    consecutiveFailures = 0
                    index++
                }
            }

            if (!backingOff) {
                VlcPlayer(
                    rtspUrl = device.rtspUrl(channel.id, sub = true),
                    muted = true,
                    smartCodecEnabled = channel.smartCodecEnabled,
                    networkCachingMs = SCREENSAVER_NETWORK_CACHING_MS,
                    modifier = Modifier.fillMaxSize(),
                    onError = {
                        consecutiveFailures++
                        if (consecutiveFailures >= cycle.size) {
                            backingOff = true
                        } else {
                            index++
                        }
                    },
                )
            }
        }
    }
}
