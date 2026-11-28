// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.shivansh.voiceboard.ai.DictationStage
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import kotlin.math.max

/**
 * Takes the place of the suggestion strip while dictating:
 * recording `[✕] [waveform] [0:07 · Groq] [✓]`, working `[✕] [spinner] [Cleaning up…]`,
 * done `[Undo] [Raw]`, or a short message.
 */
@SuppressLint("ViewConstructor")
class DictationBar(context: Context, private val controller: DictationController) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private val colors = Settings.getValues().mColors
    private val iconColor = colors.get(ColorType.TOOL_BAR_KEY)
    private val textColor = colors.get(ColorType.SUGGESTED_WORD)

    private val cancelButton = iconButton(R.drawable.vb_ic_close, R.string.vb_cancel) { controller.cancel() }
    private val doneButton = iconButton(R.drawable.vb_ic_check, R.string.vb_done) { controller.finish() }
    private val meter = LevelMeter(context, iconColor)
    private val progress = ProgressBar(context).apply { isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(iconColor) }
    private val status = TextView(context).apply {
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
    }
    private val undoChip = chip(R.drawable.vb_ic_undo, R.string.vb_undo) { controller.undo() }
    private val rawChip = chip(R.drawable.vb_ic_raw, R.string.vb_raw) { controller.useRaw() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        isClickable = true // don't let taps fall through to the hidden suggestions
        addView(cancelButton, LayoutParams((44 * dp).toInt(), LayoutParams.MATCH_PARENT))
        addView(meter, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = (4 * dp).toInt(); marginEnd = (8 * dp).toInt() })
        addView(progress, LayoutParams((24 * dp).toInt(), (24 * dp).toInt()).apply { marginStart = (8 * dp).toInt(); marginEnd = (8 * dp).toInt() })
        addView(status, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        addView(View(context), LayoutParams(0, 1, 0.0001f)) // spacer used when the meter is hidden
        addView(undoChip, chipParams())
        addView(rawChip, chipParams())
        addView(doneButton, LayoutParams((44 * dp).toInt(), LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    fun render(ui: DictationUi) {
        visibility = if (ui is DictationUi.Hidden) GONE else VISIBLE
        val spacer = getChildAt(4)
        when (ui) {
            is DictationUi.Hidden -> meter.clear()
            is DictationUi.Recording -> {
                show(cancelButton, meter, status, doneButton)
                meter.push(ui.level)
                val time = "%d:%02d".format(ui.elapsedMs / 60_000, ui.elapsedMs / 1000 % 60)
                status.text = listOfNotNull(
                    if (ui.editing) context.getString(R.string.vb_say_edit) else null, time, ui.provider
                ).joinToString(" · ")
                doneButton.contentDescription = context.getString(R.string.vb_done)
            }
            is DictationUi.Working -> {
                show(cancelButton, progress, status, spacer)
                status.setText(
                    when (ui.stage) {
                        DictationStage.TRANSCRIBING -> R.string.vb_transcribing
                        DictationStage.CLEANING -> R.string.vb_cleaning
                        DictationStage.EDITING -> R.string.vb_editing
                    }
                )
            }
            is DictationUi.Done -> {
                show(undoChip, spacer, *(if (ui.canRaw) arrayOf(rawChip) else emptyArray()))
                meter.clear()
            }
            is DictationUi.Message -> {
                show(status, spacer)
                status.text = ui.text
                meter.clear()
            }
        }
    }

    private fun show(vararg views: View) {
        for (i in 0 until childCount) getChildAt(i).visibility = if (getChildAt(i) in views) VISIBLE else GONE
        (getChildAt(4).layoutParams as LayoutParams).weight = if (getChildAt(4) in views) 1f else 0.0001f
    }

    private fun iconButton(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, icon)?.mutate()?.apply { setTint(iconColor) })
        background = null
        contentDescription = context.getString(description)
        setOnClickListener { onClick() }
    }

    /** Outlined pill with a Lucide icon; the label is the screen-reader text and long-press tooltip. */
    private fun chip(icon: Int, label: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, icon)?.mutate()?.apply { setTint(iconColor) })
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
        background = GradientDrawable().apply {
            cornerRadius = 18 * dp
            setStroke(max(1, dp.toInt()), iconColor)
        }
        contentDescription = context.getString(label)
        if (android.os.Build.VERSION.SDK_INT >= 26) tooltipText = contentDescription
        setOnClickListener { onClick() }
    }

    private fun chipParams() = LayoutParams((56 * dp).toInt(), (34 * dp).toInt()).apply { marginStart = (8 * dp).toInt() }
}

/** Scrolling bar graph of recent input levels. */
private class LevelMeter(context: Context, color: Int) : View(context) {
    private val levels = FloatArray(48)
    private var head = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeCap = Paint.Cap.ROUND }

    fun push(level: Float) {
        levels[head] = level
        head = (head + 1) % levels.size
        invalidate()
    }

    fun clear() {
        levels.fill(0f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val n = levels.size
        val step = width.toFloat() / n
        paint.strokeWidth = step * 0.55f
        val mid = height / 2f
        val maxHalf = height * 0.38f
        for (i in 0 until n) {
            val v = levels[(head + i) % n]
            val half = max(paint.strokeWidth / 2, v * maxHalf)
            val x = step * i + step / 2
            canvas.drawLine(x, mid - half, x, mid + half, paint)
        }
    }
}
