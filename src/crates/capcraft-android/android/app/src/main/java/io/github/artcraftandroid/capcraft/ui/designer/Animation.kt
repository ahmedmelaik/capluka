package io.github.artcraftandroid.capcraft.ui.designer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * Where a layer is at a moment of a video design, on top of its own place: an offset in design
 * pixels, a scale, a turn, an opacity, and how much of it shows (a wipe from the right, or the
 * letters or words of a typewriter).
 */
class AnimState {
    var alpha = 1f
    var dx = 0f
    var dy = 0f
    var scale = 1f
    var rotation = 0f
    /** 0 … 1: the share of the layer's width shown, from the right (the way Arabic reads). */
    var wipe = 1f
    /** 0 … 1: the share of the text typed; [byWords] counts words, not letters. */
    var typed = 1f
    var byWords = false
}

internal val ANIM_IN_NAMES = linkedMapOf(
    AnimIn.None to "بدون",
    AnimIn.Fade to "تلاشي",
    AnimIn.SlideUp to "صعود",
    AnimIn.SlideDown to "نزول",
    AnimIn.SlideRight to "انزلاق لليمين",
    AnimIn.SlideLeft to "انزلاق لليسار",
    AnimIn.Zoom to "تكبير",
    AnimIn.ZoomFade to "تكبير وتلاشي",
    AnimIn.Pop to "قفزة",
    AnimIn.Bounce to "ارتداد",
    AnimIn.Rotate to "دوران",
    AnimIn.Wipe to "مسح",
    AnimIn.Typewriter to "آلة كاتبة (حروف)",
    AnimIn.TypeWords to "آلة كاتبة (كلمات)",
)

internal val ANIM_LOOP_NAMES = linkedMapOf(
    AnimLoop.None to "بدون",
    AnimLoop.Pulse to "نبض",
    AnimLoop.Shake to "اهتزاز",
    AnimLoop.Wiggle to "تذبذب",
    AnimLoop.Float to "طفو",
    AnimLoop.Flicker to "وميض",
    AnimLoop.Spin to "دوران مستمر",
    AnimLoop.Swing to "تأرجح",
)

internal fun isTextOnly(a: AnimIn) = a == AnimIn.Typewriter || a == AnimIn.TypeWords

object Animator {
    /**
     * [l]'s state at [time] seconds into [d], or null when it isn't shown then. [state] is filled
     * and returned, so a frame's layers can share one.
     */
    fun at(l: Layer, d: Design, time: Float, state: AnimState = AnimState()): AnimState? {
        val m = l.motion
        val length = d.length
        val start = m.start.coerceIn(0f, length)
        val end = (m.end ?: length).coerceIn(start, length)
        if (time < start || time > end + 1e-3f) return null
        state.alpha = 1f; state.dx = 0f; state.dy = 0f; state.scale = 1f; state.rotation = 0f
        state.wipe = 1f; state.typed = 1f; state.byWords = false
        val shown = end - start
        // in and out share the time when they don't both fit
        val inDur = m.inDur.coerceAtLeast(0.05f)
        val outDur = m.outDur.coerceAtLeast(0.05f)
        val squeeze = if (inDur + outDur > shown && m.inType != AnimIn.None && m.outType != AnimIn.None) shown / (inDur + outDur) else 1f
        if (m.inType != AnimIn.None) {
            val p = ((time - start) / (inDur * squeeze)).coerceIn(0f, 1f)
            apply(m.inType, p, out = false, state, d)
        }
        if (m.outType != AnimIn.None) {
            val p = ((end - time) / (outDur * squeeze)).coerceIn(0f, 1f)
            apply(m.outType, p, out = true, state, d)
        }
        if (m.loop != AnimLoop.None) loop(m.loop, (time - start) * m.loopSpeed.coerceIn(0.1f, 5f), state, d)
        return state
    }

    /** [p] runs 0 (hidden) to 1 (in place); going out, it runs back from 1 to 0. */
    private fun apply(a: AnimIn, p: Float, out: Boolean, s: AnimState, d: Design) {
        if (p >= 1f) return
        val e = easeOutCubic(p)
        val dist = minOf(d.width, d.height) * 0.35f
        val away = if (out) -1f else 1f
        when (a) {
            AnimIn.None -> {}
            AnimIn.Fade -> s.alpha *= e
            AnimIn.SlideUp -> { s.dy += (1 - e) * dist * away; s.alpha *= fadeQuick(p) }
            AnimIn.SlideDown -> { s.dy -= (1 - e) * dist * away; s.alpha *= fadeQuick(p) }
            AnimIn.SlideRight -> { s.dx -= (1 - e) * dist * away; s.alpha *= fadeQuick(p) }
            AnimIn.SlideLeft -> { s.dx += (1 - e) * dist * away; s.alpha *= fadeQuick(p) }
            AnimIn.Zoom -> { s.scale *= e.coerceAtLeast(0.001f); s.alpha *= fadeQuick(p) }
            AnimIn.ZoomFade -> { s.scale *= 1.5f - 0.5f * e; s.alpha *= e }
            AnimIn.Pop -> { s.scale *= easeOutBack(p).coerceAtLeast(0.001f); s.alpha *= fadeQuick(p) }
            AnimIn.Bounce -> { s.dy -= (1 - easeOutBounce(p)) * dist * away; s.alpha *= fadeQuick(p) }
            AnimIn.Rotate -> { s.rotation += (1 - e) * -180f * away; s.scale *= 0.3f + 0.7f * e; s.alpha *= e }
            AnimIn.Wipe -> s.wipe = minOf(s.wipe, e)
            AnimIn.Typewriter -> s.typed = minOf(s.typed, p)
            AnimIn.TypeWords -> { s.typed = minOf(s.typed, p); s.byWords = true }
        }
    }

    private fun loop(l: AnimLoop, t: Float, s: AnimState, d: Design) {
        val unit = minOf(d.width, d.height).toFloat()
        when (l) {
            AnimLoop.None -> {}
            AnimLoop.Pulse -> s.scale *= 1f + 0.08f * heartbeat(t)
            AnimLoop.Shake -> { s.dx += sin(t * 45f) * unit * 0.008f; s.dy += sin(t * 37f + 1f) * unit * 0.004f }
            AnimLoop.Wiggle -> s.rotation += sin(t * 2f * PI.toFloat() * 1.5f) * 6f
            AnimLoop.Float -> s.dy += sin(t * 2f * PI.toFloat() * 0.5f) * unit * 0.02f
            AnimLoop.Flicker -> s.alpha *= if (sin(t * 23f) + sin(t * 37f) > 1.2f) 0.25f else 1f
            AnimLoop.Spin -> s.rotation += t * 90f
            AnimLoop.Swing -> s.rotation += sin(t * 2f * PI.toFloat() * 0.6f) * 12f
        }
    }

    private fun fadeQuick(p: Float) = (p * 3f).coerceIn(0f, 1f)
    private fun easeOutCubic(p: Float) = 1f - (1f - p).pow(3)
    private fun easeOutBack(p: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        return 1f + c3 * (p - 1f).pow(3) + c1 * (p - 1f).pow(2)
    }
    private fun easeOutBounce(p: Float): Float {
        val n = 7.5625f
        val d = 2.75f
        return when {
            p < 1f / d -> n * p * p
            p < 2f / d -> { val q = p - 1.5f / d; n * q * q + 0.75f }
            p < 2.5f / d -> { val q = p - 2.25f / d; n * q * q + 0.9375f }
            else -> { val q = p - 2.625f / d; n * q * q + 0.984375f }
        }
    }

    /** Two quick beats a second, then rest. */
    private fun heartbeat(t: Float): Float {
        val f = t - kotlin.math.floor(t)
        fun beat(c: Float) = (1f - abs(f - c) / 0.08f).coerceAtLeast(0f)
        return maxOf(beat(0.1f), beat(0.3f) * 0.7f)
    }

    /** The first [share] of [text]: whole letters, or whole words with what follows them. */
    fun typedText(text: String, share: Float, byWords: Boolean): String {
        if (share >= 1f) return text
        if (share <= 0f) return ""
        if (!byWords) {
            // whole code points, so no surrogate pair is split
            val count = text.codePointCount(0, text.length)
            val n = (count * share).toInt()
            return text.substring(0, text.offsetByCodePoints(0, n))
        }
        val words = Regex("\\S+\\s*").findAll(text).toList()
        if (words.isEmpty()) return ""
        val n = (words.size * share).toInt()
        return if (n == 0) "" else text.substring(0, words[n - 1].range.last + 1)
    }
}
