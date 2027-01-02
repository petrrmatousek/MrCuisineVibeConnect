package app.toque.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.toque.core.ai.RecipeWriting
import app.toque.core.i18n.tr

/**
 * La recette que l'IA écrit, sous les yeux : même mise en page que la proposition qui suivra, des lignes grises tant
 * que rien n'est arrivé, puis le texte lettre à lettre derrière un curseur. Les mots arrivent par paquets : ils sont
 * posés à un rythme régulier, plus vite quand il y en a beaucoup en attente.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class RecipeWritingView(c: Context, cancel: () -> Unit) : LinearLayout(c) {
    private enum class Kind { TITLE, META, INGREDIENT, STEP, SETTING, WEIGH }
    private data class Line(val kind: Kind, val text: String)

    private val head = Ui.vertical(c)
    private val ingredients = Ui.vertical(c)
    private val steps = Ui.vertical(c)
    private val stepsScroll: ScrollView
    private val ingredientsScroll: ScrollView
    private val wait = WaitLine(c)
    private val cancelButton: View
    /** Les lignes grises de chaque partie, retirées dès que son premier mot s'écrit. */
    private val ghosts = HashMap<LinearLayout, View>()

    private var lines: List<Line> = emptyList()
    /** Ligne en cours d'écriture, et combien de ses lettres sont déjà posées. */
    private var at = 0
    private var chars = 0
    private val views = ArrayList<TextView>()
    private var finished: (() -> Unit)? = null
    /** Le dernier mot est posé : la proposition arrive. */
    private var settledAt = 0L
    /** La personne a fait défiler les étapes : elles ne bougent plus toutes seules. */
    private var follow = true
    private val started = SystemClock.uptimeMillis()
    private val tick = object : Runnable {
        override fun run() { advance(); if (isAttachedToWindow) postDelayed(this, TICK_MS) }
    }

    /** La recette est entière et relue ; il reste à poser ses derniers mots. */
    val closing: Boolean get() = finished != null
    /** Ce qui est posé à l'écran, pour les essais. */
    internal val written: Int get() = lines.take(at).sumOf { it.text.length } + chars

    init {
        orientation = VERTICAL
        setPadding(Ui.u(24), Ui.u(6), Ui.u(24), Ui.u(16))
        addView(head, Ui.lp(b = 10))
        val body = Ui.horizontal(c, Gravity.TOP)
        val left = Ui.card(c)
        left.addView(Ui.text(c, tr("Ingrédients"), 23f, Ui.TEXT, Ui.MEDIUM))
        left.addView(ingredients, Ui.lp())
        val right = Ui.card(c)
        right.addView(Ui.text(c, tr("Étapes"), 23f, Ui.TEXT, Ui.MEDIUM))
        right.addView(steps, Ui.lp())
        ingredientsScroll = Ui.scroll(c, left)
        stepsScroll = Ui.scroll(c, right)
        stepsScroll.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_MOVE) follow = false; false }
        body.addView(ingredientsScroll, LayoutParams(0, Ui.MATCH, 0.42f).apply { rightMargin = Ui.u(14) })
        body.addView(stepsScroll, LayoutParams(0, Ui.MATCH, 0.58f))
        addView(body, LayoutParams(Ui.MATCH, 0, 1f))
        val bottom = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        wait.busy = true
        // Elle réfléchit tant qu'elle n'a rien écrit.
        wait.text.text = tr("L'IA réfléchit…")
        bottom.addView(wait, LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(16) })
        cancelButton = Ui.button(c, tr("Annuler"), Ui.Style.SECONDARY, height = 62, textSize = 18f) { if (!closing) cancel() }
        bottom.addView(cancelButton, Ui.lp(Ui.WRAP, Ui.WRAP))
        addView(bottom, Ui.lp(t = 12))
        ghost(head, listOf(0.5f to 30, 0.18f to 16))
        ghost(ingredients, listOf(0.62f to 18, 0.8f to 18, 0.48f to 18, 0.7f to 18, 0.55f to 18))
        ghost(steps, listOf(0.94f to 18, 0.66f to 18, 0.88f to 18, 0.42f to 18, 0.9f to 18, 0.58f to 18))
    }

    /** Un nouvel état de la recette, plus long que le précédent. */
    fun show(w: RecipeWriting) {
        val next = ArrayList<Line>()
        if (w.title.isNotEmpty()) next += Line(Kind.TITLE, w.title)
        if (w.servings > 0 && w.minutes > 0) next += Line(Kind.META, tr("%d pers.", w.servings) + " · ${w.minutes} min")
        w.ingredients.forEach { next += Line(Kind.INGREDIENT, it) }
        w.steps.forEachIndexed { i, s ->
            next += Line(Kind.STEP, "${i + 1}. ${s.text}")
            if (s.setting.isNotEmpty()) next += Line(Kind.SETTING, s.setting)
            if (s.weigh.isNotEmpty()) next += Line(Kind.WEIGH, s.weigh)
        }
        // D'habitude le texte ne fait que s'allonger. Demande repartie, ou parties dans un autre ordre : reposé d'un coup.
        val same = next.size >= at && lines.take(at) == next.take(at) && (at >= lines.size || chars == 0 ||
            next.getOrNull(at)?.let { it.kind == lines[at].kind && it.text.startsWith(lines[at].text.take(chars)) } == true)
        val count = written
        lines = next
        if (next.isNotEmpty() && !closing) wait.text.text = tr("L'IA écrit la recette…")
        if (!same) {
            at = 0
            chars = 0
            for (v in views) (v.parent as? LinearLayout)?.removeView(v)
            views.clear()
            put(count)
        }
    }

    /** La recette est relue et bonne : ses derniers mots se posent vite, puis [then]. */
    fun finish(then: () -> Unit) {
        finished = then
        cancelButton.visibility = View.INVISIBLE
        wait.busy = false
        wait.text.text = ""
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun advance() {
        val now = SystemClock.uptimeMillis()
        val pulse = 0.72f + 0.28f * Math.cos((now - started) / 1400.0 * 2 * Math.PI).toFloat()
        for (g in ghosts.values) g.alpha = pulse
        val left = lines.sumOf { it.text.length } - written
        if (left > 0) put(if (closing) maxOf(12, left / 5) else maxOf(2, left / 22))
        else finished?.let {
            if (settledAt == 0L) { settledAt = now; caret(false) }
            else if (now - settledAt >= SETTLE_MS) { finished = null; it() }
        }
    }

    /** Pose les [count] lettres suivantes. */
    private fun put(count: Int) {
        var n = count
        while (n > 0 && at < lines.size) {
            val line = lines[at]
            val v = views.getOrNull(at) ?: open(line)
            var to = minOf(line.text.length, chars + n)
            // Un émoji ne se coupe pas en deux.
            if (to < line.text.length && line.text[to - 1].isHighSurrogate()) to++
            n -= to - chars
            chars = to
            val last = at == lines.lastIndex
            if (to == line.text.length && !last) { v.text = line.text; at++; chars = 0 }
            else { v.text = withCaret(line.text.substring(0, to)); break }
        }
        if (follow) stepsScroll.post { bottom(stepsScroll) }
        ingredientsScroll.post { bottom(ingredientsScroll) }
    }

    private fun caret(on: Boolean) {
        val v = views.getOrNull(at) ?: return
        v.text = lines[at].text.take(chars).let { if (on) withCaret(it) else it }
    }

    private fun bottom(s: ScrollView) {
        val y = (s.getChildAt(0).height - s.height).coerceAtLeast(0)
        if (y > s.scrollY) s.scrollTo(0, y)
    }

    private fun open(line: Line): TextView {
        val (box, v, top) = when (line.kind) {
            Kind.TITLE -> Triple(head, Ui.text(context, "", 28f, Ui.TEXT, Ui.MEDIUM), 0)
            Kind.META -> Triple(head, Ui.text(context, "", 19f, Ui.TEXT2), 0)
            Kind.INGREDIENT -> Triple(ingredients, Ui.text(context, "", 20f, Ui.TEXT), 10)
            Kind.STEP -> Triple(steps, Ui.text(context, "", 20f, Ui.TEXT), 12)
            Kind.SETTING -> Triple(steps, Ui.text(context, "", 19f, Ui.ACCENT_INK, Ui.MEDIUM), 5)
            Kind.WEIGH -> Triple(steps, Ui.text(context, "", 19f, Ui.COOL), 5)
        }
        ghosts.remove(box)?.let { box.removeView(it) }
        box.addView(v, Ui.lp(t = top))
        views += v
        return v
    }

    private fun ghost(box: LinearLayout, bars: List<Pair<Float, Int>>) {
        val g = Ui.vertical(context)
        g.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        for ((width, height) in bars) {
            val row = Ui.horizontal(context)
            row.addView(View(context).apply { background = Ui.round(Ui.SURFACE3, height / 2f) }, LayoutParams(0, Ui.u(height), width))
            row.addView(View(context), LayoutParams(0, 1, 1f - width))
            g.addView(row, Ui.lp(t = if (box === head) 6 else 16))
        }
        ghosts[box] = g
        box.addView(g, Ui.lp())
    }

    private fun withCaret(t: String): CharSequence = SpannableString("$t\u00A0").apply {
        setSpan(Caret, t.length, t.length + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Une barre fine à la suite du dernier mot. */
    private object Caret : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = Ui.u(6)
        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val colour = paint.color
            paint.color = Ui.ACCENT
            canvas.drawRoundRect(x + Ui.u(3), y + paint.ascent() * 0.86f, x + Ui.u(6), y + paint.descent() * 0.6f, Ui.uf(1.5f), Ui.uf(1.5f), paint)
            paint.color = colour
        }
    }

    private companion object {
        const val TICK_MS = 33L
        const val SETTLE_MS = 350L
    }
}
