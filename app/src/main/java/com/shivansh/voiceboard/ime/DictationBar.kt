// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.animation.ArgbEvaluator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.shivansh.voiceboard.ai.DictationStage
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.isBrightColor
import helium314.keyboard.latin.utils.isGoodContrast
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Material's "standard" easing: quick start, soft landing. Every Vboard motion uses it, so it all feels alike. */
internal val VB_EASE = PathInterpolator(0.2f, 0f, 0f, 1f)

internal fun withAlpha(color: Int, alpha: Float) = Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

/**
 * Takes the place of the suggestion strip while dictating:
 * recording `[✕] [live wave] [0:07] [(✓)]`, working `[✕] [calm wave] [Cleaning up…]`,
 * done `[Undo] [Raw]`, or a short message. Changes between these fade and slide rather than jump.
 */
@SuppressLint("ViewConstructor")
class DictationBar(context: Context, private val controller: DictationController) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private val colors = Settings.getValues().mColors
    private val iconColor = colors.get(ColorType.TOOL_BAR_KEY)
    private val textColor = colors.get(ColorType.SUGGESTED_WORD)
    private val accent = colors.get(ColorType.ACTION_KEY_BACKGROUND)
    private val stripColor = colors.get(ColorType.STRIP_BACKGROUND)
    /** The live wave is drawn in the accent if it stands out on the strip, else in the icon colour. */
    private val waveColor = if (Color.alpha(stripColor) == 0 || isGoodContrast(accent, stripColor)) accent else iconColor

    /** The suggestions underneath; faded out while the bar is up. Set by VoiceBoardIme. */
    var underneath: View? = null

    private val cancelButton = iconButton(R.drawable.vb_ic_close, R.string.vb_cancel) { controller.cancel() }
    private val doneButton = doneButton()
    private val wave = WaveView(context, waveColor, iconColor)
    private val status = TextView(context).apply {
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        fontFeatureSettings = "tnum" // the timer's digits don't jiggle
    }
    private val spacer = View(context)
    private val undoChip = chip(R.drawable.vb_ic_undo, R.string.vb_undo) { controller.undo() }
    private val rawChip = chip(R.drawable.vb_ic_raw, R.string.vb_raw) { controller.useRaw() }

    private var shownKind: Class<*>? = null
    private var shownSecond = -1L
    private var barShown = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((4 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        isClickable = true // don't let taps fall through to the hidden suggestions
        addView(cancelButton, LayoutParams((44 * dp).toInt(), (40 * dp).toInt()))
        addView(undoChip, chipParams())
        addView(rawChip, chipParams())
        addView(wave, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = (6 * dp).toInt(); marginEnd = (10 * dp).toInt() })
        addView(status, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginEnd = (10 * dp).toInt() })
        addView(spacer, LayoutParams(0, 1, 1f)) // after the text, so messages and chips sit at the start
        addView(doneButton, LayoutParams((34 * dp).toInt(), (34 * dp).toInt()))
        visibility = GONE
    }

    fun render(ui: DictationUi) {
        val kindChanged = ui.javaClass != shownKind
        if (kindChanged && barShown && ui !is DictationUi.Hidden && isLaidOut) {
            TransitionManager.beginDelayedTransition(this, TransitionSet().apply {
                ordering = TransitionSet.ORDERING_TOGETHER
                addTransition(Fade(Fade.OUT)).addTransition(ChangeBounds()).addTransition(Fade(Fade.IN))
                duration = 180
                interpolator = VB_EASE
            })
        }
        when (ui) {
            is DictationUi.Hidden -> wave.stop()
            is DictationUi.Recording -> {
                show(cancelButton, wave, status, doneButton)
                wave.thinking = false
                wave.push(ui.level)
                val second = ui.elapsedMs / 1000
                if (kindChanged || second != shownSecond) { // the text only changes once a second
                    shownSecond = second
                    val time = "%d:%02d".format(second / 60, second % 60)
                    setStatus(if (ui.editing) "${context.getString(R.string.vb_say_edit)} · $time" else time, animate = false)
                }
            }
            is DictationUi.Working -> {
                show(cancelButton, wave, status)
                wave.thinking = true
                wave.start()
                setStatus(context.getString(
                    when (ui.stage) {
                        DictationStage.TRANSCRIBING -> R.string.vb_transcribing
                        DictationStage.CLEANING -> R.string.vb_cleaning
                        DictationStage.EDITING -> R.string.vb_editing
                    }
                ), animate = !kindChanged)
            }
            is DictationUi.Done -> {
                show(undoChip, spacer, *(if (ui.canRaw) arrayOf(rawChip) else emptyArray()))
                wave.stop()
            }
            is DictationUi.Message -> {
                show(status, spacer)
                setStatus(ui.text, animate = false)
                wave.stop()
            }
        }
        showBar(ui !is DictationUi.Hidden)
        if (kindChanged && ui !is DictationUi.Recording) shownSecond = -1
        shownKind = ui.javaClass
    }

    /** Slides the bar up over the suggestions, or fades it away and brings them back. */
    private fun showBar(visible: Boolean) {
        if (visible == barShown) return
        barShown = visible
        val under = underneath
        animate().cancel()
        under?.animate()?.cancel()
        if (visible) {
            if (visibility != VISIBLE) {
                alpha = 0f
                translationY = 6 * dp
            }
            visibility = VISIBLE
            animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(VB_EASE).start()
            under?.animate()?.alpha(0f)?.setDuration(120)?.setInterpolator(VB_EASE)
                ?.withEndAction { if (barShown) under.visibility = INVISIBLE }?.start()
        } else {
            under?.visibility = VISIBLE
            if (!isAttachedToWindow || visibility != VISIBLE) {
                visibility = GONE
                under?.alpha = 1f
                return
            }
            animate().alpha(0f).translationY(4 * dp).setDuration(150).setInterpolator(VB_EASE)
                .withEndAction { if (!barShown) { visibility = GONE; translationY = 0f } }.start()
            under?.animate()?.alpha(1f)?.setDuration(180)?.setInterpolator(VB_EASE)?.start()
        }
    }

    private fun setStatus(text: String, animate: Boolean) {
        if (status.text.toString() == text) return
        status.animate().cancel()
        if (!animate || !status.isLaidOut) {
            status.alpha = 1f
            status.text = text
            return
        }
        status.animate().alpha(0f).setDuration(90).setInterpolator(VB_EASE).withEndAction {
            status.text = text
            status.animate().alpha(1f).setDuration(140).setInterpolator(VB_EASE).start()
        }.start()
    }

    private fun show(vararg views: View) {
        for (i in 0 until childCount) getChildAt(i).let { it.visibility = if (it in views) VISIBLE else GONE }
        // a message on its own gets the same start inset as the suggestions
        status.setPaddingRelative(if (cancelButton in views) 0 else (12 * dp).toInt(), 0, 0, 0)
    }

    private fun iconButton(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, icon)?.mutate()?.apply { setTint(iconColor) })
        background = RippleDrawable(ColorStateList.valueOf(withAlpha(iconColor, 0.18f)), null, null) // borderless
        contentDescription = context.getString(description)
        setOnClickListener { onClick() }
    }

    /** The main action while recording: a filled accent circle with a check, like Gboard's mic button. */
    private fun doneButton() = ImageButton(context).apply {
        val onAccent = if (isBrightColor(accent)) 0xFF111111.toInt() else Color.WHITE
        setImageDrawable(ContextCompat.getDrawable(context, R.drawable.vb_ic_check)?.mutate()?.apply { setTint(onAccent) })
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding((7 * dp).toInt(), (7 * dp).toInt(), (7 * dp).toInt(), (7 * dp).toInt())
        background = RippleDrawable(ColorStateList.valueOf(withAlpha(onAccent, 0.25f)),
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }, null)
        contentDescription = context.getString(R.string.vb_done)
        setOnClickListener { controller.finish() }
    }

    /** Soft filled pill with an icon; the label is the screen-reader text and long-press tooltip. */
    private fun chip(icon: Int, label: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, icon)?.mutate()?.apply { setTint(iconColor) })
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
        background = RippleDrawable(ColorStateList.valueOf(withAlpha(iconColor, 0.2f)), GradientDrawable().apply {
            cornerRadius = 17 * dp
            setColor(withAlpha(iconColor, 0.10f))
        }, null)
        contentDescription = context.getString(label)
        if (android.os.Build.VERSION.SDK_INT >= 26) tooltipText = contentDescription
        setOnClickListener { onClick() }
    }

    private fun chipParams() = LayoutParams((56 * dp).toInt(), (34 * dp).toInt()).apply { marginStart = (6 * dp).toInt() }
}

/**
 * A row of rounded bars drawn every frame. While recording they follow the voice (quick to rise, slow to fall,
 * tallest in the middle, each with its own gentle wobble). While working they settle into a calm travelling
 * wave in the icon colour. Nothing scrolls or jumps, so it stays smooth at any refresh rate.
 */
private class WaveView(context: Context, private val liveColor: Int, private val calmColor: Int) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 3 * dp }
    private val heights = FloatArray(MAX_BARS)
    private val argb = ArgbEvaluator()
    private val calmTarget = withAlpha(calmColor, 0.75f)
    private val born = SystemClock.uptimeMillis()
    private var lastFrame = 0L
    private var running = false
    private var target = 0f
    private var level = 0f
    private var calm = 0f // 0 = live colour and motion, 1 = working

    var thinking = false

    fun push(value: Float) {
        target = value.coerceIn(0f, 1f)
        start()
    }

    fun start() {
        if (running) return
        running = true
        lastFrame = 0L
        postInvalidateOnAnimation()
    }

    fun stop() {
        running = false
        target = 0f; level = 0f; calm = 0f
        heights.fill(0f)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 1f / 60 else min((now - lastFrame) / 1000f, 0.1f)
        lastFrame = now
        val t = (now - born) / 1000f
        fun ease(rate: Float) = 1f - (1f - rate).pow(dt * 60f) // per-frame smoothing that ignores the refresh rate

        // while recording, a faint breath keeps the wave alive in silence
        val goal = if (thinking) 0.36f else max(target, 0.05f + 0.03f * sin(t * 2.2f))
        level += (goal - level) * ease(if (goal > level) 0.35f else 0.10f)
        calm += ((if (thinking) 1f else 0f) - calm) * ease(0.12f)
        val baseColor = argb.evaluate(calm, liveColor, calmTarget) as Int
        paint.color = baseColor

        val spacing = 7.5f * dp
        val n = max(1, min(MAX_BARS, (width / spacing).toInt()))
        val startX = (width - (n - 1) * spacing) / 2f
        val mid = height / 2f
        val minHalf = paint.strokeWidth / 2
        val maxHalf = height * 0.36f
        val centre = (n - 1) / 2f
        for (i in 0 until n) {
            val pos = if (centre == 0f) 0f else (i - centre) / centre // -1 … 1
            val envelope = 0.22f + 0.78f * exp(-pos * pos * 2.4f)
            val live = 0.62f + 0.38f * sin(t * 8.5f + i * 1.7f) * sin(t * 5.1f + i * 0.9f)
            val travel = 0.5f + 0.5f * sin(t * 6.5f - i * 0.55f)
            val wobble = live + (travel - live) * calm
            val goalHalf = minHalf + (maxHalf - minHalf) * level * envelope * wobble
            heights[i] += (goalHalf - heights[i]) * ease(0.45f)
            val half = max(minHalf, heights[i])
            val x = startX + i * spacing
            paint.alpha = (Color.alpha(baseColor) * (0.3f + 0.7f * envelope)).toInt() // bars fade towards the edges
            canvas.drawLine(x, mid - half, x, mid + half, paint)
        }
        if (running) postInvalidateOnAnimation()
    }

    companion object {
        const val MAX_BARS = 36
    }
}
