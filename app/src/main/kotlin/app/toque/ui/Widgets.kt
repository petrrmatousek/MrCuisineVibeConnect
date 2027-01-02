package app.toque.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr

/** Des valeurs au choix dans la carte d'un réglage ; celle qui est prise est pleine. */
object Choices {
    fun add(row: LinearLayout, label: String, weight: Float = 1f, onPick: () -> Unit): TextView {
        val t = Ui.fitText(row.context, 18f, 12f, Ui.TEXT, Ui.MEDIUM)
        t.text = label
        t.gravity = Gravity.CENTER
        t.setPadding(Ui.u(8), 0, Ui.u(8), 0)
        t.isClickable = true
        t.setOnClickListener { onPick() }
        row.addView(t, LinearLayout.LayoutParams(0, Ui.u(54), weight))
        return t
    }

    fun paint(t: TextView, on: Boolean) {
        t.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT2)
        t.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT else 0, 27f), 27f)
        t.isSelected = on
    }
}

/**
 * Une ligne de réglage (programmes, cuisson manuelle) : son nom, puis − valeur +. Un appui sur la ligne la donne à la
 * molette ([onSelect]) ; sur la ligne déjà choisie, il ouvre [onEdit], le pavé numérique.
 */
class ValueRow(c: Context, name: String, described: String = "", change: (Int) -> Unit) : LinearLayout(c) {
    private val value = Ui.text(c, "", 46f, Ui.TEXT, Ui.LIGHT)
    private val unit = Ui.text(c, "", 20f, Ui.TEXT2, Ui.LIGHT)
    private val buttons: List<View>
    var onSelect: () -> Unit = {}
    var onEdit: (() -> Unit)? = null
    /** Répétition à l'appui long (désactivée pendant une cuisson pour vitesse et température). */
    var repeatEnabled = true
    /** La molette tient cette ligne. */
    private var chosen = false

    init {
        orientation = HORIZONTAL
        setGravity(Gravity.CENTER_VERTICAL)
        setPadding(0, Ui.u(10), 0, Ui.u(10))
        addView(Ui.fitText(c, 20f, 13f, Ui.TEXT).apply { text = name }, LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(8) })
        buttons = listOf(-1, 1).map { dir ->
            fun go() { onSelect(); change(dir) }
            Ui.button(c, "", Ui.Style.SECONDARY, if (dir < 0) Icon.Kind.MINUS else Icon.Kind.PLUS, height = 64, padH = 0) { go() }.also {
                it.contentDescription = described + if (dir < 0) "−" else "+"
                repeatOnHold(it, { repeatEnabled }) { go() }
            }
        }
        val middle = Ui.horizontal(c, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
        middle.addView(value)
        middle.addView(unit, Ui.lp(Ui.WRAP, Ui.WRAP, l = 6, b = 8))
        addView(buttons[0], LayoutParams(Ui.u(64), Ui.u(64)))
        addView(middle, LayoutParams(Ui.u(210), Ui.WRAP))
        addView(buttons[1], LayoutParams(Ui.u(64), Ui.u(64)))
        isClickable = true
        setOnClickListener {
            val edit = onEdit
            if (chosen && edit != null) edit() else onSelect()
        }
    }

    fun set(v: String, u: String = "") {
        Ui.setText(value, v)
        Ui.setText(unit, u)
    }

    /** [shown] : la valeur prend la couleur choisie ; inutile quand la ligne est seule. */
    fun choose(on: Boolean, shown: Boolean = on) {
        chosen = on
        value.setTextColor(if (shown) { if (Ui.light) Ui.ACCENT_INK else Ui.ACCENT } else Ui.TEXT)
    }

    fun setEditable(on: Boolean) {
        for (b in buttons) Ui.setButtonEnabled(b, on)
    }

    companion object {
        /**
         * Répète l'action tant que le bouton reste appuyé (après 450 ms). S'arrête de lui-même si
         * le bouton n'est plus enfoncé ou après 40 répétitions, même si le relâchement est perdu.
         */
        fun repeatOnHold(v: View, enabled: () -> Boolean = { true }, action: () -> Unit) {
            var count = 0
            val r = object : Runnable {
                override fun run() {
                    if (!v.isPressed || !enabled() || count >= 40) return
                    count++
                    action()
                    v.postDelayed(this, 110)
                }
            }
            v.setOnTouchListener { view, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        count = 0
                        view.removeCallbacks(r)
                        view.postDelayed(r, 450)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.removeCallbacks(r)
                }
                false
            }
        }
    }
}

/** Anneau de température : valeur mesurée au centre, arc proportionnel, repère de consigne. */
class TempRing(c: Context) : View(c) {
    var actual = 0
    var target = 0
    var rpmLevel = 0
    private var actualLabel = "0°"
    private var targetLabel = tr("mesuré")
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()

    fun set(actual: Int, target: Int, rpmLevel: Int) {
        if (actual == this.actual && target == this.target && rpmLevel == this.rpmLevel) return
        if (actual != this.actual) actualLabel = "$actual°"
        if (target != this.target) targetLabel = if (target > 0) tr("consigne %d °C", target) else tr("mesuré")
        this.actual = actual
        this.target = target
        this.rpmLevel = rpmLevel
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val sw = size * 0.055f
        val cx = width / 2f
        val cy = height / 2f
        val rad = size / 2f - sw
        r.set(cx - rad, cy - rad, cx + rad, cy + rad)
        arc.strokeWidth = sw
        arc.color = Ui.SURFACE3
        canvas.drawArc(r, 135f, 270f, false, arc)
        val frac = (actual / 130f).coerceIn(0f, 1f)
        arc.color = Ui.tempColor(actual)
        if (frac > 0f) canvas.drawArc(r, 135f, 270f * frac, false, arc)
        if (target > 0) {
            val a = Math.toRadians((135 + 270 * (target / 130f).coerceIn(0f, 1f)).toDouble())
            arc.strokeWidth = sw * 0.35f
            arc.color = Ui.TEXT
            val r1 = rad - sw * 0.9f
            val r2 = rad + sw * 0.9f
            canvas.drawLine(cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(),
                cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(), arc)
        }
        text.typeface = Ui.THIN
        text.color = Ui.TEXT
        text.textSize = size * 0.30f
        canvas.drawText(actualLabel, cx + size * 0.03f, cy + size * 0.08f, text)
        text.typeface = Ui.REGULAR
        text.color = Ui.TEXT2
        text.textSize = size * 0.075f
        canvas.drawText(targetLabel, cx, cy + size * 0.22f, text)
        // barres de vitesse réelle
        val bw = size * 0.035f
        val gap = size * 0.018f
        val total = 10 * bw + 9 * gap
        var x = cx - total / 2
        val base = cy + size * 0.40f
        for (i in 1..10) {
            arc.style = Paint.Style.FILL
            arc.color = if (i <= rpmLevel) Ui.COOL else Ui.SURFACE3
            val h = size * (0.03f + 0.006f * i)
            r.set(x, base - h, x + bw, base)
            canvas.drawRoundRect(r, bw / 3, bw / 3, arc)
            x += bw + gap
        }
        arc.style = Paint.Style.STROKE
    }
}

/** Bouton « maintenir pour Turbo ». */
class HoldButton(c: Context, label: String, private val onDown: () -> Unit, private val onUp: () -> Unit) : LinearLayout(c) {
    private val text: TextView
    private val icon = Icon(c, Icon.Kind.BOLT, Ui.WARN)

    init {
        orientation = HORIZONTAL
        setGravity(Gravity.CENTER)
        setPadding(Ui.u(22), 0, Ui.u(22), 0)
        minimumHeight = Ui.u(64)
        background = Ui.round(Ui.SURFACE3, 32f)
        addView(icon, LayoutParams(Ui.u(26), Ui.u(26)).apply { rightMargin = Ui.u(10) })
        text = Ui.text(c, label, 20f, Ui.TEXT, Ui.MEDIUM)
        addView(text)
        isClickable = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                background = Ui.round(Ui.WARN, 32f)
                text.setTextColor(Ui.ON_WARN)
                // L'éclair est de la couleur du bouton allumé : il passe en blanc, sinon il disparaît.
                icon.color = android.graphics.Color.WHITE
                onDown()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                background = Ui.round(Ui.SURFACE3, 32f)
                text.setTextColor(Ui.TEXT)
                icon.color = Ui.WARN
                onUp()
            }
        }
        return true
    }
}
