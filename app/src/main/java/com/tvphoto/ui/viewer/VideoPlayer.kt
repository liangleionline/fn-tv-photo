package com.tvphoto.ui.viewer

import android.graphics.Color
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * Plays a NAS video or Live Photo clip.
 *
 * Everything about the connection belongs to [streams]: the `AccessToken` header, the
 * 访问码 cookie, the pinned certificate and the timeouts are the app's own client's, and
 * the player is handed it rather than building a connection of its own. See
 * `OkHttpDataSource` for what the opposite — a bare media3 connection — cost here, which
 * was every video on a NAS whose certificate is only pinned.
 *
 * Range requests are supported server side, which is what makes seeking work; the data
 * source asks for the byte range media3 wants and nothing more.
 *
 * ## Why one player for the whole screen, and why the view is re-pointed
 *
 * This used to build a player per URL and hand it to a `PlayerView` exactly once, in
 * `factory`, with no `update`. Three of the four things a TV viewer complains about came
 * from that one omission:
 *
 *  - **画面停在上一帧、只有声音** — `remember(url)` made a *new* player for the next clip,
 *    but `factory` only runs once per composition, so the `PlayerView` kept the *old*
 *    player. That player was released the moment the key changed, so nothing was decoding
 *    into the surface any more: the new one played audio with no surface at all, and the
 *    surface went on showing the frame it was left with.
 *  - **横屏被压成竖屏** — a surface that never learns the new clip's size keeps the previous
 *    clip's frame stretched across the view. Left on a portrait clip, the next landscape
 *    one arrives inside that portrait rectangle.
 *  - **花屏** — the same stale surface: a released decoder's last buffer is still on screen
 *    while torn/mismatched frames are composited over it.
 *
 * So there is now one player for as long as this screen shows video at all, and a clip
 * change is a `setMediaItem` on it: no second decoder to spin up, no surface to re-bind,
 * no window in which the view and the player disagree. `update` re-points the view if the
 * player itself is ever rebuilt (it is keyed on `streams`), and `onRelease` lets go of the
 * surface before the player is released.
 *
 * ## 掉帧、卡顿
 *
 * A 1080p/4K original off a NAS is read over Wi-Fi while the viewer keeps fetching what is
 * next, so two things are done here rather than left to defaults:
 *
 *  - the player buffers a minute's worth instead of media3's ~30s ceiling and starts
 *    playback on a second rather than after a full `minBuffer` — a shallow buffer turns
 *    one slow read into a visible stall;
 *  - [DefaultRenderersFactory] is asked for decoder fallback explicitly, so a clip whose
 *    first hardware codec refuses it is retried on the next one instead of dying.
 *
 * The image prefetch is stood down separately, in `ViewerScreen`: it is the other half of
 * the contention and it does not belong in the player.
 */
@Composable
fun VideoPlayer(
    url: String,
    streams: DataSource.Factory,
    playWhenReady: Boolean,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val context = LocalContext.current

    val player = remember(context, streams) {
        val renderers = DefaultRenderersFactory(context)
            // A codec that cannot handle the clip should not be the last word on it.
            .setEnableDecoderFallback(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ MIN_BUFFER_MS,
                /* maxBufferMs = */ MAX_BUFFER_MS,
                /* bufferForPlaybackMs = */ BUFFER_FOR_PLAYBACK_MS,
                /* bufferForPlaybackAfterRebufferMs = */ BUFFER_AFTER_REBUFFER_MS,
            )
            .build()
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(streams))
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                this.playWhenReady = playWhenReady
            }
    }

    // The clip, not the player, is what changes on a page turn. Re-preparing the same
    // player keeps its surface, its buffer pool and its decoders.
    LaunchedEffect(player, url) {
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
    }

    LaunchedEffect(player, playWhenReady) {
        player.playWhenReady = playWhenReady
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onFinished()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                // Fit, never fill: a clip keeps its own aspect ratio on any panel.
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                // Black, not the theme's grey, and never the last clip's frame: the
                // spinner or the shutter is the honest thing to show while the next one
                // opens.
                setShutterBackgroundColor(Color.BLACK)
                setKeepContentOnPlayerReset(false)
                setBackgroundColor(Color.BLACK)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                this.player = player
            }
        },
        // The line whose absence caused 只有声音/画面定格/花屏/被压扁: without it the view
        // keeps whatever player the factory happened to see, which for every clip after
        // the first is a released one.
        update = { view ->
            if (view.player !== player) view.player = player
        },
        onRelease = { view -> view.player = null },
    )
}

/** Enough ahead of the playhead that one slow read is not a stall. */
private const val MIN_BUFFER_MS = 30_000

/** Where the loader starts again; media3's default 50s is thin for a 4K original. */
private const val MAX_BUFFER_MS = 120_000

/** Start on a second of media rather than wait for [MIN_BUFFER_MS]. */
private const val BUFFER_FOR_PLAYBACK_MS = 1_000

/** Two seconds of cover after a rebuffer, so it does not immediately happen again. */
private const val BUFFER_AFTER_REBUFFER_MS = 2_000

private const val SEEK_INCREMENT_MS = 10_000L