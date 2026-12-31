package app.toque.ui.screens

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Ui

/**
 * Un programme du Smart, ouvert depuis la grille de [ProgramsScreen] : à gauche ce qu'il faut préparer, à droite
 * ses choix, sa durée et « Démarrer ». Les réglages et le programme lancé restent ceux de [programs].
 */
class ProgramScreen internal constructor(
    a: MainActivity, private val programs: ProgramsScreen, private val p: ProgramsScreen.Prog,
) : Screen(a) {
    override val title: String get() = p.name

    private lateinit var time: TextView
    private lateinit var unit: TextView
    private lateinit var minus: View
    private lateinit var plus: View
    private lateinit var start: View
    private var temp: TextView? = null
    private val chips = ArrayList<List<TextView>>()
    private var shownMs = 0L

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        root.addView(guide(), LinearLayout.LayoutParams(Ui.u(350), Ui.MATCH).apply { rightMargin = Ui.u(18) })
        root.addView(settings(), LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        refresh()
        return root
    }

    /** Le dessin du programme et la préparation, une phrase par ligne. */
    private fun guide(): View {
        val box = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        box.setPadding(Ui.u(24), Ui.u(14), Ui.u(24), Ui.u(18))
        box.addView(ProgramsScreen.picture(c, p, 184, 132, 84), LinearLayout.LayoutParams(Ui.u(184), Ui.u(184)))
        val lines = Ui.vertical(c)
        for (s in sentences(p.text)) {
            val row = Ui.horizontal(c, Gravity.TOP)
            val dot = View(c)
            dot.background = Ui.round(Ui.ACCENT, 4f)
            row.addView(dot, LinearLayout.LayoutParams(Ui.u(8), Ui.u(8)).apply { topMargin = Ui.u(9); rightMargin = Ui.u(12) })
            row.addView(Ui.text(c, s, 18f, Ui.TEXT).apply { setLineSpacing(0f, 1.12f) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            lines.addView(row, Ui.lp(b = 10))
        }
        box.addView(lines, Ui.lp(t = 12))
        val scroll = Ui.scroll(c, box)
        scroll.background = Ui.round(Ui.SURFACE, 26f, Ui.STROKE, 1f)
        return scroll
    }

    private fun settings(): View {
        val col = Ui.vertical(c)
        val body = Ui.vertical(c, Gravity.CENTER_VERTICAL)
        for (ch in p.choices) {
            val perRow = if (ch.labels.size > 4) 4 else ch.labels.size
            val views = ArrayList<TextView>()
            for (from in ch.labels.indices step perRow) {
                val row = Ui.horizontal(c)
                if (segmented(ch.labels.size)) Ui.segmentTrack(row)
                for (k in from until from + perRow) {
                    if (k > from && !segmented(ch.labels.size)) row.addView(View(c), LinearLayout.LayoutParams(Ui.u(8), 1))
                    if (k >= ch.labels.size) {
                        row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                        continue
                    }
                    val chip = Ui.fitText(c, 18f, 12f, Ui.TEXT, Ui.MEDIUM)
                    chip.text = ch.labels[k]
                    chip.gravity = Gravity.CENTER
                    chip.setPadding(Ui.u(8), 0, Ui.u(8), 0)
                    chip.isClickable = true
                    chip.setOnClickListener { programs.pick(p, ch, k); refresh() }
                    views += chip
                    row.addView(chip, LinearLayout.LayoutParams(0, Ui.u(56), 1f))
                }
                body.addView(row, Ui.lp(b = 8))
            }
            chips += views
        }

        val dur = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        minus = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.MINUS, height = 84) { programs.step(p, -1); refresh() }
        minus.contentDescription = "−"
        dur.addView(minus, Ui.lp(Ui.u(84), Ui.WRAP))
        val gauge = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        time = Ui.fitText(c, 68f, 40f, Ui.TEXT, Ui.LIGHT).apply { gravity = Gravity.CENTER }
        gauge.addView(time, Ui.lp(Ui.MATCH, Ui.u(80)))
        unit = Ui.text(c, "", 18f, Ui.TEXT2).apply { gravity = Gravity.CENTER }
        gauge.addView(unit, Ui.lp())
        dur.addView(gauge, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        plus = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 84) { programs.step(p, 1); refresh() }
        plus.contentDescription = "+"
        dur.addView(plus, Ui.lp(Ui.u(84), Ui.WRAP))
        body.addView(dur, Ui.lp(t = 6))

        if (p.maxC > p.minC) {
            val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
            row.addView(Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.MINUS, height = 64) { programs.stepTemp(p, -1); refresh() }, Ui.lp(Ui.u(84), Ui.WRAP))
            val value = Ui.horizontal(c, Gravity.CENTER)
            value.addView(Icon(c, Icon.Kind.THERMO, Ui.ACCENT_INK), LinearLayout.LayoutParams(Ui.u(30), Ui.u(30)).apply { rightMargin = Ui.u(8) })
            temp = Ui.text(c, "", 32f, Ui.TEXT, Ui.LIGHT).also { value.addView(it) }
            row.addView(value, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 64) { programs.stepTemp(p, 1); refresh() }, Ui.lp(Ui.u(84), Ui.WRAP))
            body.addView(row, Ui.lp(t = 16))
        }
        programs.rinseRecipeFor(p)?.let { r ->
            body.addView(Ui.button(c, tr("Recette Lidl"), Ui.Style.GHOST, Icon.Kind.BOOK, height = 52, textSize = 17f) {
                a.app.recipes.get(r)?.let { a.push(RecipeScreen(a, it)) }
            }, Ui.lp(t = 12))
        }
        // Les réglages défilent si la barre machine prend de la place ; « Démarrer » reste toujours visible.
        col.addView(Ui.scroll(c, body).apply { isFillViewport = true }, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        start = Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 80, textSize = 26f) { launch() }
        col.addView(start, Ui.lp(t = 12))
        return col
    }

    private fun refresh() {
        val (value, u) = programs.timeText(p)
        time.text = value
        unit.text = u
        val fixed = programs.fixedSeconds(p) != null
        Ui.setButtonEnabled(minus, !fixed)
        Ui.setButtonEnabled(plus, !fixed)
        temp?.text = "${p.celsius} °C"
        for ((i, row) in chips.withIndex()) for ((k, t) in row.withIndex()) {
            val on = p.choices[i].index == k
            if (segmented(row.size)) { Ui.paintSegment(t, on); continue }
            t.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT)
            t.background = Ui.pressable(if (on) Ui.round(Ui.ACCENT, 20f) else Ui.round(Ui.SURFACE2, 20f, Ui.STROKE, 1f), 20f)
            t.isSelected = on
        }
    }

    /** Quatre choix au plus tiennent sur une seule piste ; au-delà (les riz), des cases sur plusieurs lignes. */
    private fun segmented(count: Int) = count <= 4

    private fun launch() = a.startJob(programs.buildSpec(p))

    override fun onShow() {
        shownMs = SystemClock.uptimeMillis()
    }

    override fun onSnapshot(s: Snapshot) = Ui.setButtonEnabled(start, !s.busy)

    override fun onKnob(delta: Int): Boolean {
        programs.step(p, delta)
        refresh()
        return true
    }

    /** L'appui démarre, ou met en pause ce qui tourne ; un double appui sur la grille ne démarre rien. */
    override fun onKnobPress(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - shownMs < DOUBLE_PRESS_MS) return true
        if (a.snapshot.busy) a.machine.pause { a.refusal(it) }
        else {
            shownMs = now
            launch()
        }
        return true
    }

    override val wantsKnobLongPress: Boolean get() = true

    override fun onKnobLongPress(): Boolean {
        a.back()
        return true
    }

    companion object {
        private const val DOUBLE_PRESS_MS = 600L

        /** Les phrases de [text] : une fin de phrase est suivie d'une majuscule ou d'un chiffre. */
        internal fun sentences(text: String): List<String> =
            text.split(Regex("(?<=[^\\s.]{2}[.!?])\\s+(?=[\\p{Lu}\\d])")).filter { it.isNotBlank() }
    }
}
