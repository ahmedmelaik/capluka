package io.github.artcraftandroid.capcraft.ui.designer

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * The background video in the editor, played by the phone's MediaPlayer onto a TextureView under
 * the canvas. Times are seconds into the video file.
 */
internal class VideoPreview(private val file: File) {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var ready = false
    private var wantPlay = false
    private var pendingMs = 0
    var muted = false
        set(v) {
            field = v
            val vol = if (v) 0f else 1f
            runCatching { player?.setVolume(vol, vol) }
        }

    fun attach(texture: SurfaceTexture) {
        release()
        val s = Surface(texture)
        surface = s
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setDataSource(file.path)
            mp.setSurface(s)
            val vol = if (muted) 0f else 1f
            mp.setVolume(vol, vol)
            mp.setOnPreparedListener {
                ready = true
                it.seekTo(pendingMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                if (wantPlay) it.start()
            }
            mp.prepareAsync()
        }
    }

    fun seek(seconds: Float) {
        pendingMs = (seconds * 1000).roundToInt().coerceAtLeast(0)
        if (ready) runCatching { player?.seekTo(pendingMs.toLong(), MediaPlayer.SEEK_CLOSEST) }
    }

    fun play(seconds: Float) {
        wantPlay = true
        seek(seconds)
        if (ready) runCatching { player?.start() }
    }

    fun pause() {
        wantPlay = false
        if (ready) runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    fun release() {
        ready = false
        runCatching { player?.release() }
        player = null
        runCatching { surface?.release() }
        surface = null
    }
}

/**
 * The video filling a [width] × [height] pixel box at ([x], [y]), cropped to cover it like the
 * export does, with the background filter.
 */
@Composable
internal fun VideoUnderlay(preview: VideoPreview, file: File, filter: FilterKind, x: Float, y: Float, width: Float, height: Float) {
    val density = LocalDensity.current
    val info by produceState<VideoFiles.Info?>(null, file.path) {
        value = withContext(Dispatchers.IO) { runCatching { VideoFiles.info(file) }.getOrNull() }
    }
    key(file.path) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = preview.attach(st)
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            preview.release()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
            update = { tv ->
                val i = info
                if (i != null && width > 0f && height > 0f) {
                    val va = i.w / i.h.toFloat()
                    val a = width / height
                    val sx = if (va > a) va / a else 1f
                    val sy = if (va > a) 1f else a / va
                    tv.setTransform(Matrix().apply { setScale(sx, sy, width / 2f, height / 2f) })
                }
                val cf = DesignRenderer.colorFilter(filter, 1f, 0f, 0f, 0f)
                tv.setLayerPaint(if (cf == null) null else Paint().apply { colorFilter = cf })
            },
            // absolute: the canvas draws in left-to-right pixels even though the screen is right-to-left
            modifier = Modifier
                .absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(with(density) { width.toDp() }, with(density) { height.toDp() }),
        )
    }
}
