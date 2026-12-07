package com.hiktv.viewer.data

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** Grid video quality. High plays the main stream (sharper, ~4x the pixels of
 * Low); Low plays the substream (lighter on bandwidth/GPU composite cost).
 * Decoder-instance budgets are unaffected either way - MediaCodec counts
 * concurrent sessions, not resolution. */
enum class GridQuality { High, Low }

/**
 * True display aspect ratio for this DVR's cameras, measured directly rather
 * than assumed: ISAPI reports the main stream as 960x1080 and the substream as
 * 352x288, but every /picture snapshot (any channel, either stream) decodes as
 * 704x576 - the classic PAL 4CIF/CIF pixel grid, genuinely 4:3 once its pixel
 * aspect is applied. Used as the default tile/box shape until a live
 * VlcPlayer reports the real per-channel aspect from the stream's own SAR.
 */
const val DEFAULT_DISPLAY_ASPECT = 4f / 3f

/** One saved Hikvision DVR/NVR. Compose-stable: all collection fields are immutable. */
@Immutable
data class Device(
    val id: String,              // stable key: serial number if known, else "host:port"
    val host: String,
    val port: Int = 80,
    val rtspPort: Int = 554,
    val username: String = "",
    val password: String = "",
    val useHttps: Boolean = false,
    val model: String = "",      // from /ISAPI/System/deviceInfo
    val channels: ImmutableList<Channel> = persistentListOf(),
    val gridQuality: GridQuality = GridQuality.High,
    // 0 = off, and off by default: with FLAG_KEEP_SCREEN_ON now held during
    // playback, the system screensaver can no longer interrupt an active
    // viewing session, but this in-app timer still would - it fires from
    // exactly the passive-grid-watching scenario ("app is open why it goes to
    // screensaver") that prompted this feature. Opt-in fallback for TVs that
    // won't accept CameraDreamService as the real system screensaver, not a
    // default behavior.
    val idleTimeoutMinutes: Int = 0,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    fun httpBaseUrl(): String {
        val scheme = if (useHttps) "https" else "http"
        return "$scheme://$host:$port"
    }

    /**
     * channel is the physical channel number (1-based). The main and substream
     * are both anamorphic on this DVR - ISAPI reports 960x1080 (main) / 352x288
     * (sub) as the *coded* size, but the true display aspect is 4:3 in both
     * cases (measured: /picture snapshots decode as 704x576 regardless of
     * channel or stream, and libVLC reports SAR 3:2 on the main stream). Grid
     * tiles pick main vs. sub per [Device.gridQuality]; snapshot fallback
     * always requests sub (see SnapshotPoller/GridScreen for why).
     */
    fun snapshotUrl(channel: Int, sub: Boolean = false): String =
        "${httpBaseUrl()}/ISAPI/Streaming/channels/${streamId(channel, sub)}/picture?t=" +
            System.currentTimeMillis()

    fun deviceInfoUrl(): String = "${httpBaseUrl()}/ISAPI/System/deviceInfo"

    fun rtspUrl(channel: Int, sub: Boolean = false): String {
        val encUser = java.net.URLEncoder.encode(username, "UTF-8")
        val encPass = java.net.URLEncoder.encode(password, "UTF-8")
        return "rtsp://$encUser:$encPass@$host:$rtspPort/Streaming/Channels/${streamId(channel, sub)}"
    }
}

/**
 * ISAPI stream id: (channel * 100) + streamType, streamType 1=main 2=sub.
 * Confirmed against Hikvision's own doc and a live device: this is arithmetic,
 * not string concatenation - matters once channel numbers reach two digits.
 */
fun streamId(channel: Int, sub: Boolean): Int = channel * 100 + if (sub) 2 else 1

/** One physical channel on a [Device], as enumerated from the DVR itself. */
@Immutable
data class Channel(
    val id: Int,                    // physical channel number, e.g. 3
    val name: String,                // real name from the DVR, "Channel N" if blank
    val online: Boolean,
    val mainCodec: String,           // "H.265" / "H.264" / "MJPEG", from videoCodecType
    val subCodec: String,
    val hasAudio: Boolean,           // from Audio/enabled
    val smartCodecEnabled: Boolean,  // from SmartCodec/enabled (Hikvision H.265+/H.264+)
)
