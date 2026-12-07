package com.hiktv.viewer.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

private const val TAG = "VlcPlayer"

/**
 * One shared LibVLC engine for the whole app (the documented pattern - many
 * MediaPlayers per LibVLC instance, not one LibVLC each). Per-channel tuning
 * (smart-codec threading/caching) is applied per-Media via addOption, not
 * baked into this instance-wide default.
 */
private object VlcEngine {
    @Volatile private var instance: LibVLC? = null

    fun get(context: Context): LibVLC = instance ?: synchronized(this) {
        instance ?: LibVLC(
            context.applicationContext,
            arrayListOf("--rtsp-tcp", "--network-caching=150"),
        ).also { instance = it }
    }
}

/**
 * True while at least one [VlcPlayer] anywhere in the app is attached and
 * playing. MainActivity holds the screen on only while this is true, so the
 * TV's own screensaver/idle timeout doesn't take over an actively-watched
 * camera - but also isn't suppressed forever just because the app is open on
 * a settings or credentials screen. mutableIntStateOf is Compose Snapshot
 * state regardless of where it's created, so reading [isPlaying] inside a
 * composable (as MainActivity does) recomposes on change with no extra
 * plumbing needed.
 */
object ActiveVideoTracker {
    private var count by mutableIntStateOf(0)
    val isPlaying: Boolean get() = count > 0
    internal fun increment() { count++ }
    internal fun decrement() { count-- }
}

/**
 * Plays an RTSP stream via libVLC, forced to RTSP-over-TCP (Hikvision over UDP
 * is a known source of dropped packets / the black-frame symptom). When
 * [smartCodecEnabled] is true (Hikvision's proprietary H.265+/H.264+), lowers
 * avcodec threading and raises network caching for that stream only - the
 * documented mitigation for the frame-threading interaction that variant
 * triggers at low frame rates. [networkCachingMs] overrides the instance-wide
 * 150ms default per-Media, for callers that want a deeper jitter buffer than
 * interactive latency allows (the screensaver, running unattended). Calls
 * [onError] once if the stream fails to play, so the caller can fall back
 * (e.g. to the snapshot poller). Calls [onDisplayAspect] with the true
 * display aspect ratio (width * sarNum/sarDen / height) once libVLC reports
 * the video track's dimensions - Hikvision's DVRs encode anamorphically
 * (measured: 960x1080 coded, SAR 3:2, i.e. genuinely 4:3 content), so the raw
 * coded width/height must never be used directly for layout.
 *
 * A single MediaPlayer's full lifecycle (create, attach, play; stop, detach,
 * release, in that order) lives in one DisposableEffect keyed on the stream
 * identity, deliberately not muted - splitting create/play/attach across
 * several sibling effects risked release() racing ahead of stop() on
 * teardown, a native use-after-free on the ordinary "open a camera, press
 * Back" path. Mute is a separate, lightweight LaunchedEffect with no
 * teardown of its own.
 *
 * The effect is additionally keyed on host-lifecycle state (>= STARTED), so
 * a backgrounded caller (e.g. MainActivity behind the screensaver dream)
 * actually releases its decoder instead of holding it indefinitely - Compose
 * only pauses the composition clock on ON_STOP, it does not dispose the
 * composition, so without this gate onDispose here never runs until the
 * Activity is destroyed.
 */
@Composable
fun VlcPlayer(
    rtspUrl: String,
    muted: Boolean,
    smartCodecEnabled: Boolean,
    modifier: Modifier = Modifier,
    networkCachingMs: Int? = null,
    onError: (() -> Unit)? = null,
    onDisplayAspect: ((Float) -> Unit)? = null,
) {
    val context = LocalContext.current
    val libVLC = remember { VlcEngine.get(context) }
    val currentOnError = rememberUpdatedState(onError)
    val currentOnAspect = rememberUpdatedState(onDisplayAspect)
    val videoLayout = remember { VLCVideoLayout(context) }

    var currentPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)

    DisposableEffect(rtspUrl, smartCodecEnabled, networkCachingMs, isStarted) {
        if (!isStarted) {
            return@DisposableEffect onDispose { }
        }

        val player = MediaPlayer(libVLC)
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.EncounteredError -> currentOnError.value?.invoke()
                MediaPlayer.Event.Vout, MediaPlayer.Event.ESSelected -> {
                    val track = runCatching { player.currentVideoTrack }.getOrNull()
                    if (track != null && track.width > 0 && track.height > 0) {
                        val sarNum = if (track.sarNum > 0) track.sarNum else 1
                        val sarDen = if (track.sarDen > 0) track.sarDen else 1
                        var w = track.width.toFloat() * sarNum / sarDen
                        var h = track.height.toFloat()
                        if (track.orientation == IMedia.VideoTrack.Orientation.LeftBottom ||
                            track.orientation == IMedia.VideoTrack.Orientation.RightTop
                        ) {
                            val swap = w; w = h; h = swap
                        }
                        Log.d(TAG, "video track ${track.width}x${track.height} sar=$sarNum:$sarDen -> aspect=${w / h}")
                        currentOnAspect.value?.invoke(w / h)
                    }
                }
                else -> {}
            }
        }
        player.attachViews(videoLayout, null, false, false)
        // A single effective caching value, not two "network-caching" options
        // stacked (an explicit networkCachingMs should simply win over the
        // SmartCodec default, not depend on however libVLC happens to
        // resolve a duplicate per-Media option).
        val effectiveNetworkCachingMs = networkCachingMs ?: if (smartCodecEnabled) 300 else null
        val media = Media(libVLC, Uri.parse(rtspUrl)).apply {
            setHWDecoderEnabled(true, false)
            if (smartCodecEnabled) {
                addOption(":avcodec-threads=1")
            }
            effectiveNetworkCachingMs?.let { addOption(":network-caching=$it") }
        }
        player.media = media
        media.release()
        player.play()
        currentPlayer = player
        ActiveVideoTracker.increment()

        onDispose {
            currentPlayer = null
            ActiveVideoTracker.decrement()
            player.stop()
            player.detachViews()
            player.release()
        }
    }

    LaunchedEffect(currentPlayer, muted) {
        currentPlayer?.setVolume(if (muted) 0 else 100)
    }

    AndroidView(modifier = modifier.fillMaxSize(), factory = { videoLayout })
}
