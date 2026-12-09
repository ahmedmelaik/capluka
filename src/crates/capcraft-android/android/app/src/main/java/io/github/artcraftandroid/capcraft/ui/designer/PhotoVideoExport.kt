package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Writes a photo video: the frames drawn by [PvRenderer] into H.264, the chosen music turned into
 * AAC for exactly the video's length (looped when shorter, faded in and out), the two put together
 * in one MP4 in the gallery under Movies/Capluka.
 */
class PhotoVideoExporter(context: Context) {
    private val app = context.applicationContext

    companion object {
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val TIMEOUT_US = 10_000L
        private const val FPS = VideoExporter.FPS

        private fun even16(v: Float) = max(16, (v / 16f).roundToInt() * 16)
    }

    data class Size(val w: Int, val h: Int, val encoder: String)

    /** The video in the gallery; [musicSkipped] when the music could not be read and the video has no sound. */
    data class Result(val uri: Uri, val musicSkipped: Boolean)

    /** The size for [shortSide], brought down until the phone's encoder takes it. */
    fun sizeFor(ratio: PvRatio, shortSide: Int): Size {
        for (target in listOf(shortSide, 720, 540, 360).filter { it <= shortSide }) {
            val s = target / min(ratio.w, ratio.h).toFloat()
            val w = even16(ratio.w * s)
            val h = even16(ratio.h * s)
            VideoExporter.encoderFor(w, h)?.let { return Size(w, h, it) }
        }
        error("لا يوجد مُرمّز فيديو يدعم هذا المقاس على هذا الجهاز")
    }

    /** Writes the video and returns its gallery uri. [onProgress] gets 0 … 1; cancelling stops it and leaves nothing. */
    suspend fun export(project: PvProject, shortSide: Int, onProgress: (Float) -> Unit): Result {
        require(project.photos.isNotEmpty()) { "اختر صورًا أولًا" }
        val size = sizeFor(project.ratio, shortSide)
        val stamp = System.nanoTime()
        val video = File(app.cacheDir, "pv_video_$stamp.mp4")
        val audio = File(app.cacheDir, "pv_audio_$stamp.m4a")
        val final = File(app.cacheDir, "pv_final_$stamp.mp4")
        try {
            val assets = PvAssets(app, project, size.w, size.h, preview = false)
            val renderer = PvRenderer(project, assets, size.w, size.h)
            val total = renderer.timeline.total
            val musicShare = if (project.music != null) 0.08f else 0f
            encodeVideo(renderer, size, total, video) { p -> onProgress(p * (0.9f - musicShare)) }
            val music = project.music
            val withSound = if (music != null) {
                try {
                    encodeMusic(music.uri, total, audio)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
            } else false
            onProgress(0.92f)
            val out = if (withSound) {
                mux(video, audio, final)
                final
            } else video
            onProgress(0.96f)
            val uri = VideoOut.publish(app, out, project.title.ifBlank { "فيديو" })
            onProgress(1f)
            return Result(uri, musicSkipped = music != null && !withSound)
        } finally {
            video.delete()
            audio.delete()
            final.delete()
        }
    }

    private suspend fun encodeVideo(renderer: PvRenderer, size: Size, seconds: Float, out: File, onProgress: (Float) -> Unit) {
        val w = size.w
        val h = size.h
        val frames = max(1, (seconds * FPS).roundToInt())
        val format = MediaFormat.createVideoFormat(MIME, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (w.toLong() * h * FPS * 0.14).toInt().coerceIn(2_000_000, 20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createByCodecName(size.encoder)
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        var started = false
        try {
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val canvas = Canvas(bitmap)
            val pixels = IntArray(w * h)
            val info = MediaCodec.BufferInfo()
            var track = -1

            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val o = enc.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        o == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end) return
                            if (++idle > 500) error("المُرمّز توقف عن الاستجابة")
                        }
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = mux.addTrack(enc.outputFormat)
                            mux.start()
                            started = true
                        }
                        o >= 0 -> {
                            val buf = enc.getOutputBuffer(o)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && started && buf != null) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                mux.writeSampleData(track, buf, info)
                            }
                            enc.releaseOutputBuffer(o, false)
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
                bitmap.eraseColor(Color.BLACK)
                renderer.draw(canvas, i / FPS.toFloat())
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                val index = inputIndex()
                val image = enc.getInputImage(index) ?: error("المُرمّز لا يدعم هذا النوع من الإدخال")
                VideoOut.fillYuv(image, pixels, w, h)
                enc.queueInputBuffer(index, 0, w * h * 3 / 2, i * 1_000_000L / FPS, 0)
                drain(false)
                onProgress((i + 1) / frames.toFloat())
            }
            val end = inputIndex()
            enc.queueInputBuffer(end, 0, 0, frames * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            if (!started) error("لم يُنتِج المُرمّز أي إطار")
            mux.stop()
            started = false
        } finally {
            runCatching { enc.stop() }
            runCatching { enc.release() }
            if (started) runCatching { mux.stop() }
            runCatching { mux.release() }
            bitmap.recycle()
        }
    }

    /**
     * Decodes the music at [uri] and encodes [seconds] of it as AAC into [out]: from its start,
     * again from the start when it ends sooner, rising over the first second and dying away over the
     * last 2.5.
     */
    private suspend fun encodeMusic(uri: Uri, seconds: Float, out: File) {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        var mux: MediaMuxer? = null
        var started = false
        try {
            ex.setDataSource(app, uri, null)
            val trackIndex = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("لا يوجد صوت في هذا الملف")
            ex.selectTrack(trackIndex)
            val inFormat = ex.getTrackFormat(trackIndex)
            val d = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            dec = d
            d.configure(inFormat, null, null, 0)
            d.start()

            var rate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var srcChannels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            val outChannels = min(2, max(1, srcChannels))
            var totalFrames = (seconds * rate).toLong()
            var written = 0L
            var fadeIn = rate * 1L
            var fadeOut = (rate * 2.5f).toLong()

            val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            enc = e
            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            var encConfigured = false
            var track = -1
            val einfo = MediaCodec.BufferInfo()

            fun configureEncoder() {
                val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, outChannels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
                }
                e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                e.start()
                encConfigured = true
            }

            fun drainEncoder(end: Boolean) {
                var idle = 0
                while (true) {
                    val o = e.dequeueOutputBuffer(einfo, TIMEOUT_US)
                    when {
                        o == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end) return
                            if (++idle > 500) error("مُرمّز الصوت توقف عن الاستجابة")
                        }
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = m.addTrack(e.outputFormat)
                            m.start()
                            started = true
                        }
                        o >= 0 -> {
                            val buf = e.getOutputBuffer(o)
                            if (einfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) einfo.size = 0
                            if (einfo.size > 0 && started && buf != null) {
                                buf.position(einfo.offset)
                                buf.limit(einfo.offset + einfo.size)
                                m.writeSampleData(track, buf, einfo)
                            }
                            e.releaseOutputBuffer(o, false)
                            if (einfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }

            /** Puts interleaved 16-bit [pcm] frames into the encoder. */
            fun feed(pcm: ShortArray, frames: Int) {
                var at = 0
                while (at < frames) {
                    val i = e.dequeueInputBuffer(TIMEOUT_US)
                    if (i < 0) { drainEncoder(false); continue }
                    val buf = e.getInputBuffer(i)!!
                    buf.clear()
                    val room = buf.remaining() / (2 * outChannels)
                    val n = min(room, frames - at)
                    val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    sb.put(pcm, at * outChannels, n * outChannels)
                    val pts = written * 1_000_000L / rate
                    e.queueInputBuffer(i, 0, n * outChannels * 2, pts, 0)
                    written += n
                    at += n
                    drainEncoder(false)
                }
            }

            val dinfo = MediaCodec.BufferInfo()
            var inputDone = false
            var loops = 0
            var anyOutput = false
            while (written < totalFrames) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val i = d.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val buf = d.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            // the end of the music: from the start again, or the end of the input when it gave nothing
                            if (anyOutput && loops < 200) {
                                loops++
                                ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                d.queueInputBuffer(i, 0, 0, 0, 0)
                            } else {
                                d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                        } else {
                            d.queueInputBuffer(i, 0, n, ex.sampleTime.coerceAtLeast(0), 0)
                            ex.advance()
                        }
                    }
                }
                val o = d.dequeueOutputBuffer(dinfo, TIMEOUT_US)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = d.outputFormat
                        if (!encConfigured) {
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            srcChannels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            // the decoder's rate can differ from the file's (HE-AAC doubles it)
                            totalFrames = (seconds * rate).toLong()
                            fadeIn = rate * 1L
                            fadeOut = (rate * 2.5f).toLong()
                        }
                    }
                    o >= 0 -> {
                        if (!encConfigured) configureEncoder()
                        val buf = d.getOutputBuffer(o)
                        if (buf != null && dinfo.size > 0) {
                            anyOutput = true
                            buf.position(dinfo.offset)
                            buf.limit(dinfo.offset + dinfo.size)
                            val bytesPer = if (floatPcm) 4 else 2
                            val frames = dinfo.size / (bytesPer * srcChannels)
                            val take = min(frames.toLong(), totalFrames - written).toInt()
                            val pcm = ShortArray(take * outChannels)
                            val le = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
                            for (f in 0 until take) {
                                val pos = written + f
                                val gain = min(
                                    min(1f, pos / fadeIn.toFloat()),
                                    min(1f, (totalFrames - pos) / fadeOut.toFloat()),
                                ).coerceIn(0f, 1f)
                                for (ch in 0 until outChannels) {
                                    val idx = f * srcChannels + min(ch, srcChannels - 1)
                                    val v = if (floatPcm) le.getFloat(idx * 4) * 32767f else le.getShort(idx * 2).toFloat()
                                    pcm[f * outChannels + ch] = (v * gain).roundToInt().coerceIn(-32768, 32767).toShort()
                                }
                            }
                            if (take > 0) feed(pcm, take)
                        }
                        d.releaseOutputBuffer(o, false)
                        if (dinfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            if (!encConfigured) error("تعذّر قراءة الصوت")
            // end of stream for the encoder
            while (true) {
                val i = e.dequeueInputBuffer(TIMEOUT_US)
                if (i >= 0) {
                    e.queueInputBuffer(i, 0, 0, written * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drainEncoder(false)
            }
            drainEncoder(true)
            if (!started) error("لم يُنتِج مُرمّز الصوت شيئًا")
            m.stop()
            started = false
        } finally {
            runCatching { dec?.stop() }
            runCatching { dec?.release() }
            runCatching { enc?.stop() }
            runCatching { enc?.release() }
            if (started) runCatching { mux?.stop() }
            runCatching { mux?.release() }
            ex.release()
        }
    }

    /** The video track of [video] and the sound of [audio], into [out]. */
    private suspend fun mux(video: File, audio: File, out: File) {
        val vx = MediaExtractor()
        val ax = MediaExtractor()
        val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            vx.setDataSource(video.path)
            ax.setDataSource(audio.path)
            vx.selectTrack(0)
            ax.selectTrack(0)
            val vt = m.addTrack(vx.getTrackFormat(0))
            val at = m.addTrack(ax.getTrackFormat(0))
            m.start()
            started = true
            val buf = ByteBuffer.allocateDirect(4 shl 20)
            val info = MediaCodec.BufferInfo()
            for ((ex, track) in listOf(vx to vt, ax to at)) {
                while (true) {
                    coroutineContext.ensureActive()
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, n, ex.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    m.writeSampleData(track, buf, info)
                    ex.advance()
                }
            }
            m.stop()
            started = false
        } finally {
            if (started) runCatching { m.stop() }
            runCatching { m.release() }
            vx.release()
            ax.release()
        }
    }
}
