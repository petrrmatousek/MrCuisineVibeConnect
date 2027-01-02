package app.toque.ui.screens

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.robot.Feature
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.StockPictures
import app.toque.ui.Ui
import app.toque.ui.ValueCard
import app.toque.ui.ValueKeypad

/**
 * Un programme du Smart, ouvert depuis la grille de [ProgramsScreen] : une seule carte, avec à gauche sa photo
 * de l'appli d'origine (sinon son dessin), ce qu'il faut préparer et le gobelet, à droite une ligne par réglage et
 * « Démarrer ». Les réglages et le programme lancé restent ceux de [programs].
 */
class ProgramScreen internal constructor(
    a: MainActivity, private val programs: ProgramsScreen, private val p: ProgramsScreen.Prog,
) : Screen(a) {
    override val title: String get() = p.name

    private lateinit var time: ValueRow
    private lateinit var start: View
    private var temp: ValueRow? = null
    /** La molette tient la température, choisie en touchant sa ligne ; sinon la durée. */
    private var onTemp = false
    /** La couleur choisie, lisible sur le fond : le dessin et la valeur que tient la molette. */
    private val strong: Int get() = if (Ui.light) Ui.ACCENT_INK else Ui.ACCENT
    private val chips = ArrayList<List<TextView>>()
    private var shownMs = 0L

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        // La carte garde la même taille d'un programme à l'autre ; ses deux côtés y sont centrés.
        val card = Ui.card(c, 28f)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(Ui.u(28), 0, Ui.u(34), 0)
        card.addView(guide(), LinearLayout.LayoutParams(Ui.u(312), Ui.WRAP).apply { rightMargin = Ui.u(40) })
        card.addView(settings(), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        root.addView(card, Ui.lp(h = Ui.MATCH))
        refresh()
        return root
    }

    /** La photo du programme et la préparation, une phrase par paragraphe. */
    private fun guide(): View {
        val box = Ui.vertical(c)
        box.setPadding(0, Ui.u(20), 0, Ui.u(20))
        // Un long texte prend la place de la photo plutôt que de défiler.
        val size = if (p.text.length > LONG_TEXT) 200 else 240
        box.addView(StockPictures.view(c, p.feature, Ui.u(size)) {
            Icon(c, p.icon, strong).apply { layoutParams = Ui.flp(Ui.u(DRAWING), Ui.u(DRAWING), Gravity.CENTER) }
        }, LinearLayout.LayoutParams(Ui.u(size), Ui.u(size)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        for ((i, s) in sentences(p.text).withIndex())
            box.addView(Ui.text(c, UNIT.replace(s, "\u00A0"), 19f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = if (i == 0) 18 else 8))
        cup(p.feature)?.let { (on, text) ->
            val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
            row.addView(Icon(c, if (on) Icon.Kind.CUP else Icon.Kind.CUP_OFF, strong), LinearLayout.LayoutParams(Ui.u(28), Ui.u(28)).apply { rightMargin = Ui.u(10) })
            row.addView(Ui.text(c, text, 19f, Ui.TEXT, Ui.MEDIUM), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            box.addView(row, Ui.lp(t = 16))
        }
        programs.rinseRecipeFor(p)?.let { r ->
            box.addView(Ui.button(c, tr("Recette Lidl"), Ui.Style.GHOST, Icon.Kind.BOOK, height = 52, textSize = 17f) {
                a.app.recipes.get(r)?.let { a.push(RecipeScreen(a, it)) }
            }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 16))
        }
        return Ui.scroll(c, box)
    }

    private fun settings(): View {
        val col = Ui.vertical(c)
        col.setPadding(0, Ui.u(16), 0, Ui.u(16))
        val lines = Ui.vertical(c)
        fun line(v: View) {
            if (lines.childCount > 0) lines.addView(Ui.divider(c))
            lines.addView(v)
        }
        for (ch in p.choices) line(choice(ch))
        time = ValueRow(tr("Durée"), "", temperature = false) { programs.step(p, it) }
        // Le pavé compte en minutes et secondes : pas pour les programmes de plusieurs heures.
        if (p.max < 100 * 60) time.onEdit = {
            if (programs.fixedSeconds(p) == null) ValueKeypad.time(a, p.seconds, p.min, p.max) { p.seconds = it.coerceIn(p.min, p.max); refresh() }
        }
        line(time.view)
        if (p.maxC > p.minC) temp = ValueRow(tr("Température"), tr("Température") + " ", temperature = true) { programs.stepTemp(p, it) }.also { line(it.view) }
        // Les lignes défilent si la barre machine prend de la place ; « Démarrer » reste toujours visible.
        col.addView(Ui.scroll(c, lines), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP, 0f).apply { weight = 1f })
        start = Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 76, textSize = 25f) { launch() }
        col.addView(start, Ui.lp(t = 18))
        return col
    }

    /** Un choix : son nom s'il en faut un, puis ses valeurs ; celle qui est prise est pleine. */
    private fun choice(ch: ProgramsScreen.Choice): View {
        val perLine = if (ch.labels.size > 4) 4 else ch.labels.size
        val views = ArrayList<TextView>()
        val lines = Ui.vertical(c)
        for (from in ch.labels.indices step perLine) {
            val row = Ui.horizontal(c)
            for (k in from until from + perLine) {
                if (k >= ch.labels.size) {
                    row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                    continue
                }
                val t = Ui.fitText(c, 18f, 12f, Ui.TEXT, Ui.MEDIUM)
                t.text = ch.labels[k]
                t.gravity = Gravity.CENTER
                t.setPadding(Ui.u(8), 0, Ui.u(8), 0)
                t.isClickable = true
                t.setOnClickListener { programs.pick(p, ch, k); refresh() }
                views += t
                row.addView(t, LinearLayout.LayoutParams(0, Ui.u(54), 1f))
            }
            lines.addView(row, Ui.lp())
        }
        chips += views
        val box = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        box.setPadding(0, Ui.u(15), 0, Ui.u(15))
        if (ch.name.isNotEmpty()) box.addView(Ui.fitText(c, 20f, 13f, Ui.TEXT).apply { text = ch.name }, LinearLayout.LayoutParams(Ui.u(NAME), Ui.WRAP))
        box.addView(lines, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        return box
    }

    /** Une valeur : son nom, puis − valeur +. Un appui sur la ligne la donne à la molette, un autre ouvre [onEdit]. */
    private inner class ValueRow(name: String, described: String, private val temperature: Boolean, change: (Int) -> Unit) {
        val view = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        var onEdit: (() -> Unit)? = null
        private val value = Ui.text(c, "", 46f, Ui.TEXT, Ui.LIGHT)
        private val unit = Ui.text(c, "", 20f, Ui.TEXT2, Ui.LIGHT)
        private val buttons: List<View>

        init {
            view.setPadding(0, Ui.u(10), 0, Ui.u(10))
            view.addView(Ui.text(c, name, 20f, Ui.TEXT), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            buttons = listOf(-1, 1).map { dir ->
                fun go() { onTemp = temperature; change(dir); refresh() }
                Ui.button(c, "", Ui.Style.SECONDARY, if (dir < 0) Icon.Kind.MINUS else Icon.Kind.PLUS, height = 64, padH = 0) { go() }.also {
                    it.contentDescription = described + if (dir < 0) "−" else "+"
                    ValueCard.repeatOnHold(it) { go() }
                }
            }
            val middle = Ui.horizontal(c, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
            middle.addView(value)
            middle.addView(unit, Ui.lp(Ui.WRAP, Ui.WRAP, l = 6, b = 8))
            view.addView(buttons[0], LinearLayout.LayoutParams(Ui.u(64), Ui.u(64)))
            view.addView(middle, LinearLayout.LayoutParams(Ui.u(210), Ui.WRAP))
            view.addView(buttons[1], LinearLayout.LayoutParams(Ui.u(64), Ui.u(64)))
            view.isClickable = true
            view.setOnClickListener {
                val edit = onEdit
                if (onTemp == temperature && edit != null) edit() else { onTemp = temperature; refresh() }
            }
        }

        /** [held] : la molette tient cette ligne et il y en a une autre. */
        fun set(v: String, u: String, held: Boolean, editable: Boolean = true) {
            value.text = v
            value.setTextColor(if (held) strong else Ui.TEXT)
            unit.text = u
            for (b in buttons) Ui.setButtonEnabled(b, editable)
        }
    }

    private fun refresh() {
        val (value, unit) = programs.timeText(p)
        time.set(value, unit, held = temp != null && !onTemp, editable = programs.fixedSeconds(p) == null)
        temp?.set("${p.celsius}", "°C", held = onTemp)
        for ((i, row) in chips.withIndex()) for ((k, t) in row.withIndex()) {
            val on = p.choices[i].index == k
            t.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT2)
            t.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT else 0, 27f), 27f)
            t.isSelected = on
        }
    }

    private fun launch() = a.startJob(programs.buildSpec(p))

    override fun onShow() {
        shownMs = SystemClock.uptimeMillis()
    }

    override fun onSnapshot(s: Snapshot) = Ui.setButtonEnabled(start, !s.busy)

    override fun onKnob(delta: Int): Boolean {
        if (onTemp) programs.stepTemp(p, delta) else programs.step(p, delta)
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
        private const val DRAWING = 180
        private const val LONG_TEXT = 115
        private const val NAME = 120

        /** L'espace entre un nombre et son unité, à ne pas couper en fin de ligne. */
        private val UNIT = Regex("(?<=\\d) (?=(?:l|L|g|kg|s|min|h|°C)(?![\\p{L}]))")

        /**
         * Le gobelet du couvercle pendant le programme [f] : en place ou non, et la phrase à montrer. D'après l'appli
         * d'origine (bouilloire), le manuel (retiré sous la vitesse 4 seulement) et les recettes Lidl : rissoler se fait
         * sans, pour que la vapeur sorte ; les plateaux vapeur remplacent le couvercle ; la râpe a le sien.
         */
        internal fun cup(f: Feature): Pair<Boolean, String>? = when (f) {
            Feature.TOAST, Feature.SLICER -> false to tr("Sans le gobelet")
            Feature.STEAM -> true to tr("Gobelet avec le panier, pas avec les plateaux vapeur")
            Feature.KNEAD, Feature.CLEANING, Feature.MIXER, Feature.SMOOTHIE, Feature.EGGS, Feature.SOUS_VIDE, Feature.SLOW_COOK,
            Feature.FERMENT, Feature.RICE, Feature.KETTLE, Feature.REHEAT, Feature.THICKEN -> true to tr("Avec le gobelet")
            else -> null
        }

        /** Les phrases de [text] : une fin de phrase est suivie d'une majuscule ou d'un chiffre. */
        internal fun sentences(text: String): List<String> =
            text.split(Regex("(?<=[^\\s.]{2}[.!?])\\s+(?=[\\p{Lu}\\d])")).filter { it.isNotBlank() }
    }
}
