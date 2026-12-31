package app.toque.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Une ligne d'état et, tant que [busy], un arc qui tourne devant elle : une longue attente ne ressemble
 * pas à une panne. L'arc ne tourne que montré.
 */
internal class WaitLine(c: Context) : LinearLayout(c) {
    val text: TextView = Ui.text(c, "", 18f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }
    private val arc = Arc(c)

    var busy: Boolean
        get() = arc.visibility == VISIBLE
        set(value) {
            if (value == busy) return
            arc.visibility = if (value) VISIBLE else GONE
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        arc.visibility = GONE
        addView(arc, LayoutParams(Ui.u(SIZE), Ui.u(SIZE)).apply { rightMargin = Ui.u(16) })
        addView(text, LayoutParams(0, Ui.WRAP, 1f))
    }

    private class Arc(c: Context) : View(c) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Ui.SURFACE3 }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = Ui.ACCENT
        }
        private val oval = RectF()
        private var angle = 0f
        private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1_100L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                angle = it.animatedValue as Float
                invalidate()
            }
        }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        /** Appelé aussi quand un parent, ou l'écran entier, est caché ou remontré. */
        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            turn(isAttachedToWindow && isShown)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            turn(isShown)
        }

        override fun onDetachedFromWindow() {
            turn(false)
            super.onDetachedFromWindow()
        }

        private fun turn(on: Boolean) {
            if (!on) spin.cancel() else if (!spin.isStarted) spin.start()
        }

        override fun onDraw(canvas: Canvas) {
            val w = minOf(width, height) / 10f
            val r = minOf(width, height) / 2f - w
            if (r <= 0f) return
            track.strokeWidth = w
            stroke.strokeWidth = w
            val cx = width / 2f
            val cy = height / 2f
            oval.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawCircle(cx, cy, r, track)
            canvas.drawArc(oval, angle - 90f, 90f, false, stroke)
        }
    }

    private companion object { const val SIZE = 52 }
}
