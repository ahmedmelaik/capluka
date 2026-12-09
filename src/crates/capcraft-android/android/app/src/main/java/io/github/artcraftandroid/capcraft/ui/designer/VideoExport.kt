package io.github.artcraftandroid.capcraft.ui.designer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Background videos: copying them in, reading their size and length, and taking frames. */
object VideoFiles {
    data class Imported(val file: String, val w: Int, val h: Int, val length: Float)

    data class Info(val w: Int, val h: Int, val length: Float)

    /** Size as shown (rotation applied) and length in seconds. */
    fun info(file: File): Info {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(w > 0 && h > 0 && ms > 0) { "not a video" }
            return Info(w, h, ms / 1000f)
        } finally {
            r.release()
        }
    }

    /** Copies the video at [uri] into [dir]. */
    fun import(context: Context, dir: File, uri: Uri): Imported {
        dir.mkdirs()
        val mime = context.contentResolver.getType(uri)
        val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "mp4"
        val name = "vid_${newId()}.$ext"
        val out = File(dir, name)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
            input.use { i -> FileOutputStream(out).use { o -> i.copyTo(o, 1 shl 16) } }
            val info = info(out)
            return Imported(name, info.w, info.h, info.length)
        } catch (e: Throwable) {
            out.delete()
            throw e
        }
    }

    /** The frame at [seconds], at most [maxW] × [maxH], or null. */
    fun frame(file: File, seconds: Float, maxW: Int, maxH: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.path)
            r.getScaledFrameAtTime((seconds * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxW, maxH)
        } catch (e: Throwable) {
            null
        } finally {
            r.release()
        }
    }
}

/**
 * Renders a design to an H.264 MP4 frame by frame (each frame drawn by [DesignRenderer], so the video
 * is exactly what the editor shows), with the background video's sound when it has AAC sound, and
 * puts it in the gallery under Movies/Capluka.
 */
class VideoExporter(context: Context, private val store: DesignStore) {
    private val app = context.applicationContext

    companion object {
        const val FPS = 30
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val TIMEOUT_US = 10_000L

        private fun even16(v: Float) = max(16, (v / 16f).roundToInt() * 16)

        /** The first encoder that takes [w] × [h], or null. */
        fun encoderFor(w: Int, h: Int): String? =
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
                info.isEncoder &&
                    info.supportedTypes.any { it.equals(MIME, ignoreCase = true) } &&
                    runCatching { info.getCapabilitiesForType(MIME).videoCapabilities?.isSizeSupported(w, h) == true }.getOrDefault(false)
            }?.name
    }

    data class Size(val w: Int, val h: Int, val encoder: String)

    /** The output size for [shortSide] (e.g. 1080), brought down until the phone's encoder takes it. */
    fun sizeFor(d: Design, shortSide: Int): Size {
        for (target in listOf(shortSide, 720, 540, 360).filter { it <= shortSide }) {
            val s = target / min(d.width, d.height).toFloat()
            val w = even16(d.width * s)
            val h = even16(d.height * s)
            encoderFor(w, h)?.let { return Size(w, h, it) }
        }
        error("لا يوجد مُرمّز فيديو يدعم هذا المقاس على هذا الجهاز")
    }

    /**
     * Writes the video and returns its gallery uri. [onProgress] gets 0 … 1. Cancelling the calling
     * coroutine stops it and leaves nothing behind.
     */
    suspend fun export(d: Design, shortSide: Int, onProgress: (Float) -> Unit): Uri {
        val size = sizeFor(d, shortSide)
        val w = size.w
        val h = size.h
        val dir = store.dir(d.id)
        val tmp = File(app.cacheDir, "designer_export_${System.nanoTime()}.mp4")
        val frames = max(1, (d.length * FPS).roundToInt())
        val videoFile = d.bg.video?.let { File(dir, it) }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var retriever: MediaMetadataRetriever? = null
        var extractor: MediaExtractor? = null
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        var muxerStarted = false
        try {
            // the background video's sound, when the muxer can take it as it is
            var audioFormat: MediaFormat? = null
            var audioIndex = -1
            if (videoFile != null && !d.bg.muted) {
                val ex = MediaExtractor()
                runCatching {
                    ex.setDataSource(videoFile.path)
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC) {
                            audioFormat = f
                            audioIndex = i
                            break
                        }
                    }
                }
                if (audioIndex >= 0) extractor = ex else ex.release()
            }

            val format = MediaFormat.createVideoFormat(MIME, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, (w.toLong() * h * FPS * 0.13).toInt().coerceIn(1_500_000, 20_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createByCodecName(size.encoder)
            codec = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            if (videoFile != null) retriever = MediaMetadataRetriever().apply { setDataSource(videoFile.path) }
            val renderer = DesignRenderer(app, dir, maxImageSide = max(w, h).coerceAtMost(4096))
            val canvas = Canvas(bitmap)
            val pixels = IntArray(w * h)
            val info = MediaCodec.BufferInfo()
            var videoTrack = -1
            var audioTrack = -1
            var lastFrame: Bitmap? = null

            fun drain(endOfStream: Boolean) {
                var idle = 0
                while (true) {
                    val out = enc.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        out == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) return
                            if (++idle > 500) error("المُرمّز توقف عن الاستجابة")
                        }
                        out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = mux.addTrack(enc.outputFormat)
                            audioFormat?.let { audioTrack = mux.addTrack(it) }
                            mux.start()
                            muxerStarted = true
                        }
                        out >= 0 -> {
                            val buf = enc.getOutputBuffer(out)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && muxerStarted && buf != null) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                mux.writeSampleData(videoTrack, buf, info)
                            }
                            enc.releaseOutputBuffer(out, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }

            fun inputIndex(): Int {
                var tries = 0
                while (true) {
                    val i = enc.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) return i
                    drain(false)
                    if (++tries > 1000) error("المُرمّز توقف عن الاستجابة")
                }
            }

            for (i in 0 until frames) {
                coroutineContext.ensureActive()
                val t = i / FPS.toFloat()
                val frame = retriever?.let { r ->
                    runCatching {
                        r.getScaledFrameAtTime(((d.bg.videoStart + t) * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                    }.getOrNull()
                }
                if (frame != null) {
                    lastFrame?.recycle()
                    lastFrame = frame
                }
                bitmap.eraseColor(Color.BLACK)
                val count = canvas.save()
                canvas.scale(w / d.width.toFloat(), h / d.height.toFloat())
                renderer.draw(canvas, d, 1f, t, lastFrame)
                canvas.restoreToCount(count)
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

                val index = inputIndex()
                val image = enc.getInputImage(index) ?: error("المُرمّز لا يدعم هذا النوع من الإدخال")
                fillYuv(image, pixels, w, h)
                enc.queueInputBuffer(index, 0, w * h * 3 / 2, i * 1_000_000L / FPS, 0)
                drain(false)
                onProgress(0.92f * (i + 1) / frames)
            }
            lastFrame?.recycle()
            val end = inputIndex()
            enc.queueInputBuffer(end, 0, 0, frames * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            if (!muxerStarted) error("لم يُنتِج المُرمّز أي إطار")

            // the sound, from the design's start in the video for as long as the design
            val ex = extractor
            if (ex != null && audioTrack >= 0) {
                ex.selectTrack(audioIndex)
                val startUs = (d.bg.videoStart * 1_000_000).toLong()
                val endUs = startUs + (d.length * 1_000_000).toLong()
                ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val cap = audioFormat?.let { f -> if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0 } ?: 0
                val buf = ByteBuffer.allocateDirect(max(cap, 256 * 1024))
                val ainfo = MediaCodec.BufferInfo()
                while (true) {
                    coroutineContext.ensureActive()
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    val time = ex.sampleTime
                    if (time > endUs) break
                    if (time >= startUs) {
                        ainfo.set(0, n, time - startUs, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        mux.writeSampleData(audioTrack, buf, ainfo)
                    }
                    ex.advance()
                }
            }
            mux.stop()
            muxerStarted = false
            mux.release()
            muxer = null
            onProgress(0.97f)
            val uri = publish(tmp, d.name)
            onProgress(1f)
            return uri
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { retriever?.release() }
            runCatching { extractor?.release() }
            bitmap.recycle()
            tmp.delete()
        }
    }

    private fun publish(file: File, name: String): Uri = VideoOut.publish(app, file, name)

    private fun fillYuv(image: Image, argb: IntArray, w: Int, h: Int) = VideoOut.fillYuv(image, argb, w, h)
}

/** Shared by every exporter: ARGB frames into the encoder, finished files into the gallery. */
internal object VideoOut {
    /** Copies the finished file into the gallery. */
    fun publish(app: Context, file: File, name: String): Uri {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safe}_$stamp.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Capluka")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = app.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("تعذّر إنشاء ملف الفيديو")
        try {
            val out = resolver.openOutputStream(uri) ?: error("تعذّر كتابة ملف الفيديو")
            out.use { o -> FileInputStream(file).use { it.copyTo(o, 1 shl 16) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** ARGB pixels into the encoder's YUV 4:2:0 image (BT.601, video range), whatever its layout. */
    fun fillYuv(image: Image, argb: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val yBuf = planes[0].buffer
        val yRow = planes[0].rowStride
        val yPix = planes[0].pixelStride
        val uBuf = planes[1].buffer
        val uRow = planes[1].rowStride
        val uPix = planes[1].pixelStride
        val vBuf = planes[2].buffer
        val vRow = planes[2].rowStride
        val vPix = planes[2].pixelStride
        val line = ByteArray(w)
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) {
                val c = argb[base + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                line[x] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
            }
            if (yPix == 1) {
                yBuf.position(y * yRow)
                yBuf.put(line, 0, w)
            } else {
                for (x in 0 until w) yBuf.put(y * yRow + x * yPix, line[x])
            }
        }
        val cw = w / 2
        val ch = h / 2
        for (y in 0 until ch) {
            val row0 = (y * 2) * w
            val row1 = row0 + w
            for (x in 0 until cw) {
                // the average of the 2 × 2 block
                val a = argb[row0 + x * 2]
                val b2 = argb[row0 + x * 2 + 1]
                val c2 = argb[row1 + x * 2]
                val d2 = argb[row1 + x * 2 + 1]
                val r = (((a shr 16) and 0xFF) + ((b2 shr 16) and 0xFF) + ((c2 shr 16) and 0xFF) + ((d2 shr 16) and 0xFF)) shr 2
                val g = (((a shr 8) and 0xFF) + ((b2 shr 8) and 0xFF) + ((c2 shr 8) and 0xFF) + ((d2 shr 8) and 0xFF)) shr 2
                val b = ((a and 0xFF) + (b2 and 0xFF) + (c2 and 0xFF) + (d2 and 0xFF)) shr 2
                val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                uBuf.put(y * uRow + x * uPix, u.coerceIn(0, 255).toByte())
                vBuf.put(y * vRow + x * vPix, v.coerceIn(0, 255).toByte())
            }
        }
    }
}
