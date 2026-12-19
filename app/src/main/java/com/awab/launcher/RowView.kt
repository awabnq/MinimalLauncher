package com.awab.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView

/**
 * A focusable text row whose selection is a thin vertical line on its left:  | YouTube
 *
 * Moving focus animates it: the old row's line shrinks away and the new row's line grows in,
 * flowing in the direction the D-pad moved (down = top-to-bottom, up = bottom-to-top), while the
 * text eases a few dp to the right and brightens. It's all drawn in onDraw from one animated
 * value, so each focus change only redraws the two rows involved — no layout passes, no extra
 * views, nothing allocated per frame.
 */
class RowView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextView(context, attrs) {

    private enum class Pivot { TOP, BOTTOM, CENTER }

    private val lineWidth = context.dpf(2.5f)
    private val movingLineWidth = context.dpf(4f)
    private val textShift = context.dpf(6f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val interpolator = DecelerateInterpolator(1.6f)

    private var amount = 0f
    private var pivot = Pivot.TOP
    private var animator: ValueAnimator? = null

    /** Reorder mode: accent-coloured, thicker line at full height. */
    var moving = false
        set(value) {
            if (field == value) return
            field = value
            paint.color = if (value) ACCENT else Color.WHITE
            invalidate()
        }

    init {
        isFocusable = true
        isClickable = true
        isLongClickable = true
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        // Room for the line on the left and for the text's focus shift on the right.
        setPadding(context.dp(16), context.dp(7), context.dp(12) + textShift.toInt(), context.dp(7))
        Fonts.apply(this)
        applyAmount()
    }

    fun setTextSizeSp(sp: Float) = setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)

    // Text and icon never overlap, so alpha can be applied per draw call without an offscreen
    // buffer. This is what keeps the dim/bright animation cheap on the stick's GPU.
    override fun hasOverlappingRendering() = false

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        val dir = if (direction != 0) direction else FocusDir.last
        pivot = when (dir) {
            View.FOCUS_DOWN, View.FOCUS_FORWARD -> if (gainFocus) Pivot.TOP else Pivot.BOTTOM
            View.FOCUS_UP, View.FOCUS_BACKWARD -> if (gainFocus) Pivot.BOTTOM else Pivot.TOP
            else -> Pivot.CENTER
        }
        animateTo(if (gainFocus) 1f else 0f)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        if (!isAttachedToWindow || !isShown) {
            amount = target
            applyAmount()
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(amount, target).apply {
            duration = (DURATION * kotlin.math.abs(target - amount)).toLong().coerceAtLeast(60L)
            interpolator = this@RowView.interpolator
            addUpdateListener {
                amount = it.animatedValue as Float
                applyAmount()
                invalidate()
            }
            start()
        }
    }

    private fun applyAmount() {
        alpha = REST_ALPHA + (1f - REST_ALPHA) * amount
    }

    override fun onDraw(canvas: Canvas) {
        val a = if (moving) 1f else amount
        if (a > 0.01f) {
            val top0 = paddingTop.toFloat()
            val full = (height - paddingTop - paddingBottom).toFloat()
            val h = full * a
            val top = when (if (moving) Pivot.CENTER else pivot) {
                Pivot.TOP -> top0
                Pivot.BOTTOM -> top0 + full - h
                Pivot.CENTER -> top0 + (full - h) / 2f
            }
            val w = if (moving) movingLineWidth else lineWidth
            canvas.drawRoundRect(0f, top, w, top + h, w / 2f, w / 2f, paint)
        }
        val shift = textShift * (if (moving) 1f else amount)
        if (shift > 0.01f) {
            val save = canvas.save()
            canvas.translate(shift, 0f)
            super.onDraw(canvas)
            canvas.restoreToCount(save)
        } else {
            super.onDraw(canvas)
        }
    }

    companion object {
        const val REST_ALPHA = 0.6f
        const val DURATION = 190L
        val ACCENT = Color.rgb(0x8F, 0xE3, 0xD2)
    }
}
