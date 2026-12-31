package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.ConnectPrograms
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.Limits
import app.toque.core.machine.Programs
import app.toque.core.machine.Snapshot
import app.toque.core.protocol.SmartProgram
import app.toque.core.recipes.ManualPresets
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepSettings
import app.toque.core.robot.Feature
import app.toque.core.robot.RobotProfiles
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.KnobFocus
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.StockPictures
import app.toque.ui.TouchWatch
import app.toque.ui.Ui

/**
 * Programmes automatiques. Smart : une grille de ronds, comme son appli d'origine ; chacun ouvre [ProgramScreen].
 * Connect : une carte par programme, réglée et lancée sur place.
 * Programmes automatiques : pétrir, vapeur, rissoler (ceux de l'appli d'origine), nettoyage (+ Turbo).
 * Seulement ceux du robot choisi : le Smart a en plus ses propres programmes (mixer, sous-vide…).
 * [openOnCleaning] : ouvert sur le nettoyage (fin de recette) ; le programme part comme d'habitude, par « Démarrer » ou la molette.
 */
class ProgramsScreen(a: MainActivity, openOnCleaning: Boolean = false) : Screen(a) {
    override val title = tr("Programmes")

    internal data class Prog(
        val feature: Feature, val icon: Icon.Kind, val name: String, val text: String,
        var seconds: Int, val min: Int, val max: Int, val step: Int,
        /** Température réglable (programmes du Smart à température exacte) : valeur, bornes ; 0 sinon. */
        var celsius: Int = 0, val minC: Int = 0, val maxC: Int = 0,
        /** Choix de la carte (pâte, taille et cuisson des œufs, riz) ; [onChoice] peut régler la durée. */
        val choices: List<Choice> = emptyList(), val onChoice: (Prog) -> Unit = {},
        val make: (Long, Int) -> JobSpec,
    ) {
        lateinit var value: TextView
        lateinit var unit: TextView
        var temp: TextView? = null
        lateinit var card: LinearLayout
        lateinit var start: View
        lateinit var minusIcon: Icon
        lateinit var plusIcon: Icon
    }

    /** Un choix parmi quelques valeurs, un bouton pour chacune ([ProgramScreen]). */
    internal class Choice(val labels: List<String>, var index: Int = 0)

    private fun smart(f: Feature, icon: Icon.Kind, text: String, p: SmartProgram, default: Int, step: Int,
                      choices: List<Choice> = emptyList(), onChoice: (Prog) -> Unit = {},
                      make: (Long, Int) -> JobSpec = { ms, c -> Programs.smartProgram(p, ms, f.label, celsius = c.takeIf { it > 0 }) }) =
        Prog(f, icon, f.label, text, default, p.minS, p.maxS, step,
            celsius = if (p.minCelsius < p.maxCelsius) p.celsius else 0, minC = p.minCelsius, maxC = p.maxCelsius,
            choices = choices, onChoice = onChoice, make = make)

    private val isSmart = RobotProfiles.active != RobotProfiles.MC_CONNECT
    private val dough = Choice(Programs.Dough.values().map { it.label })
    private val eggSize = Choice(Programs.EggSize.values().map { it.label })
    private val eggDoneness = Choice(Programs.EggDoneness.values().map { it.label })
    private val rice = Choice(Programs.Rice.values().map { it.label })
    private val thicken = Choice(Programs.Thicken.values().map { it.label })

    /** Smart : un seul nettoyage, au choix rinçage rapide, celui de Toque (réglable) ou long. */
    private val cleanKind = Choice(listOf(Feature.PREWASH.label, tr("Nettoyage normal"), Feature.LONG_CLEAN.label), 1)

    /** Durée affichée d'un nettoyage de l'appli d'origine, non réglable ; null pour tout le reste. */
    internal fun fixedSeconds(p: Prog): Int? = if (!isSmart || p.feature != Feature.CLEANING) null else when (cleanKind.index) {
        0 -> 90
        2 -> Programs.LONG_CLEAN_WASH_S
        else -> null
    }

    private val all = listOf(
        // Smart : les trois pâtes de l'appli d'origine, 2 min (sa durée conseillée).
        if (isSmart) Prog(Feature.KNEAD, Icon.Kind.ROLLING_PIN, JobKind.KNEAD.label,
            tr("Ferme : pain, pâtes. Molle : pâte levée, brioche. Liquide : crêpes. 1 kg de farine au plus."),
            120, 30, 120, 5, choices = listOf(dough)) { ms, _ -> Programs.smartMalaxer(Programs.Dough.values()[dough.index], ms) }
        else Prog(Feature.KNEAD, Icon.Kind.ROLLING_PIN, JobKind.KNEAD.label, tr("Pâtes à pain, pizza, brioche. Alterne sens inverse et normal à vitesse 4."),
            45, 30, 120, 5) { ms, _ -> Programs.knead(ms) },
        Prog(Feature.STEAM, Icon.Kind.STEAMER, JobKind.STEAM.label,
            if (isSmart) tr("Eau : 1 L avec les plateaux vapeur, 500 g avec le panier, et 150 g de plus par 10 min ajoutées.")
            else tr("Mettez au moins 500 g d'eau dans le bol. 120 °C, la lame reste immobile."),
            1200, 300, 3600, 60) { ms, _ -> Programs.steam(ms) },
        Prog(Feature.TOAST, Icon.Kind.PAN, JobKind.TOAST.label, tr("Dorer oignons, lardons, viandes à 130 °C, avec un brassage doux en sens inverse."),
            420, 180, 840, 30) { ms, _ -> Programs.toast(ms) },
        Prog(Feature.YOGURT, Icon.Kind.JAR, Feature.YOGURT.label,
            tr("Lait tiède ensemencé, couvercle fermé. Garde %d °C sans remuer : la lame reste immobile.", Programs.YOGURT_C),
            8 * 3600, 6 * 3600, Limits.MAX_MS_FERMENT.toInt() / 1000, 15 * 60) { ms, _ -> Programs.yogurt(ms) },
        if (isSmart) Prog(Feature.CLEANING, Icon.Kind.SPRAY, tr("Nettoyage"),
            tr("1 L d'eau chaude et une goutte de liquide vaisselle. Le nettoyage long chauffe d'abord l'eau à 40 °C."),
            90, 60, 180, 15, choices = listOf(cleanKind)) { ms, _ -> when (cleanKind.index) {
                0 -> Programs.smartPrelavage(Feature.PREWASH.label)
                2 -> Programs.smartNettoyageLong(Feature.LONG_CLEAN.label)
                else -> Programs.clean(ms)
            } }
        else Prog(Feature.CLEANING, Icon.Kind.SPRAY, tr("Nettoyage"), tr("1 L d'eau chaude et une goutte de liquide vaisselle. La vitesse monte de 4 à 10."),
            90, 60, 180, 15) { ms, _ -> Programs.clean(ms) },
        // Programmes du Monsieur Cuisine Smart, avec les trames de son appli d'origine.
        smart(Feature.MIXER, Icon.Kind.BOWL, tr("Purées, soupes mixées, compotes. Vitesse 8, sans chauffe."), SmartProgram.MIXER, 30, 10),
        smart(Feature.SMOOTHIE, Icon.Kind.GLASS, tr("Fruits et glace pilée. Vitesse 10, sans chauffe."), SmartProgram.SMOOTHIE, 60, 10),
        if (isSmart) smart(Feature.EGGS, Icon.Kind.EGGS, tr("500 g d'eau froide, 6 œufs froids au plus dans le panier. Refroidissez-les ensuite à l'eau."),
            SmartProgram.EGGS, 8 * 60, 60, choices = listOf(eggSize, eggDoneness), onChoice = { p ->
                p.seconds = Programs.eggSeconds(Programs.EggSize.values()[eggSize.index], Programs.EggDoneness.values()[eggDoneness.index])
            })
        else smart(Feature.EGGS, Icon.Kind.EGGS, tr("Œufs dans le panier vapeur, eau dans le bol. La durée fait la cuisson."), SmartProgram.EGGS, 8 * 60, 60),
        smart(Feature.SOUS_VIDE, Icon.Kind.WATER_BATH, tr("Bain d'eau à température précise, sachets fermés. Brassage doux."), SmartProgram.SOUS_VIDE, 3600, 15 * 60),
        smart(Feature.SLOW_COOK, Icon.Kind.POT, tr("Cuisson lente : brasse 30 s toutes les 2 min 30 pendant 10 min, puis sans remuer."),
            SmartProgram.MIJOTER_BRASSE, 2 * 3600, 15 * 60) { ms, c -> Programs.smartMijoter(ms, Feature.SLOW_COOK.label, c.takeIf { it > 0 }) },
        smart(Feature.FERMENT, Icon.Kind.RISING, tr("Yaourts, pâtes levées : brasse 5 min, puis garde la température."),
            SmartProgram.FERMENTER_BRASSE, 8 * 3600, 30 * 60) { ms, c -> Programs.smartFermenter(ms, Feature.FERMENT.label, c.takeIf { it > 0 }) },
        if (isSmart) smart(Feature.RICE, Icon.Kind.RICE, tr("200 g de riz dans le panier, 1,5 L d'eau froide versée dessus, une pincée de sel. Durée : celle du paquet + 10 min."),
            SmartProgram.RICE, Programs.riceSeconds(Programs.Rice.PARBOILED), 60, choices = listOf(rice), onChoice = { p ->
                p.seconds = Programs.riceSeconds(Programs.Rice.values()[rice.index])
            })
        else smart(Feature.RICE, Icon.Kind.RICE, tr("Riz à 100 °C en remuant doucement en sens inverse."), SmartProgram.RICE, 30 * 60, 60),
        if (isSmart) smart(Feature.KETTLE, Icon.Kind.KETTLE, tr("Chauffe l'eau et s'arrête dès qu'elle bout, au plus tard à la fin de la durée."),
            SmartProgram.KETTLE, 10 * 60, 60) { ms, _ -> Programs.smartKettle(ms, Feature.KETTLE.label) }
        else smart(Feature.KETTLE, Icon.Kind.KETTLE, tr("Chauffe l'eau à 100 °C en remuant doucement."), SmartProgram.KETTLE, 10 * 60, 60),
        smart(Feature.SLICER, Icon.Kind.GRATER, StepSettings.hint(StepProgram.SLICER), SmartProgram.SLICER, 30, 10).copy(min = 10),
        Prog(Feature.REHEAT, Icon.Kind.SOUP, Feature.REHEAT.label,
            tr("Soupes, sauces, plats mijotés : 2 L au plus. Brassage doux en sens inverse, les morceaux restent entiers. Vérifiez que le plat est bien chaud partout avant de servir."),
            10 * 60, 2 * 60, 40 * 60, 60, celsius = Programs.REHEAT_C, minC = Programs.REHEAT_MIN_C, maxC = Programs.REHEAT_MAX_C) { ms, c -> Programs.reheat(ms, c) },
        Prog(Feature.THICKEN, Icon.Kind.WHISK, Feature.THICKEN.label,
            tr("Mettez tout à froid dans le bol, farine ou fécule comprise : 1 L au plus. La lame tourne sans arrêt, sans grumeaux. Trop liquide : ajoutez 1 ou 2 min."),
            Programs.Thicken.SAUCE.minutes * 60, 2 * 60, 30 * 60, 60, celsius = Programs.Thicken.SAUCE.celsius,
            minC = Programs.THICKEN_MIN_C, maxC = Programs.THICKEN_MAX_C, choices = listOf(thicken), onChoice = { p ->
                Programs.Thicken.values()[thicken.index].let { p.seconds = it.minutes * 60; p.celsius = it.celsius }
            }) { ms, c -> Programs.thicken(ms, c) },
    )
    private val isConnect = RobotProfiles.active == RobotProfiles.MC_CONNECT
    private val progs = run {
        val emulate = isConnect && a.prefs.emulateSmartPrograms
        val shown = all.filter {
            RobotProfiles.active.capabilities.has(it.feature) ||
                (emulate && it.feature in EMULATED_SMART_FEATURES)
        }
        // Réglages › Cuisson › Programmes affichés (#130) ; le nettoyage reste là quand on l'ouvre pour lui.
        val hidden = a.prefs.hiddenPrograms
        val order = features(a.prefs.programOrder, a.prefs)
        shown.filter { it.feature.name !in hidden || (openOnCleaning && it.feature == Feature.CLEANING) }.ifEmpty { shown }
            .sortedBy { order.indexOf(it.feature) }
    }.map { p ->
        if (isConnect && !RobotProfiles.active.capabilities.has(p.feature)) {
            val capMax = Limits.MAX_MS_DEFAULT.toInt() / 1000
            if (p.max > capMax) {
                val newMin = minOf(p.min, 15 * 60)
                p.copy(
                    seconds = p.seconds.coerceIn(newMin, capMax),
                    min = newMin,
                    max = capMax,
                )
            } else p
        } else p
    }.onEach { p ->
        if (p.maxC > p.minC) {
            val temps = allowedTemps(p)
            if (temps.isNotEmpty() && p.celsius !in temps) {
                p.celsius = temps.minByOrNull { kotlin.math.abs(it - p.celsius) } ?: temps.first()
            }
        }
    }
    private val cleaning = progs.indexOfFirst { it.feature == Feature.CLEANING }
    private var selected = if (openOnCleaning && cleaning >= 0) cleaning else 0
    private var focusedIndex = selected
    private var editing = false
    private var lastStartMs = 0L
    private lateinit var turbo: HoldButton
    private lateinit var presetArea: FrameLayout

    companion object {
        /** Hauteur minimale d'une ligne de la grille du Smart : le rond, le nom et un peu d'air. */
        private const val TILE_MIN = 128

        /** L'écran du nettoyage, ouvert en fin de recette. */
        fun forCleaning(a: MainActivity): Screen {
            val programs = ProgramsScreen(a, openOnCleaning = true)
            val p = programs.progs.firstOrNull { it.feature == Feature.CLEANING }
            return if (programs.isSmart && p != null) ProgramScreen(a, programs, p) else programs
        }

        /** Écran d'un programme : sa photo dans l'appli d'origine, sur [size], ou le dessin de Toque sur [badgeSize]. */
        internal fun picture(c: android.content.Context, p: Prog, size: Int, badgeSize: Int, iconSize: Int): View =
            StockPictures.view(c, p.feature, Ui.u(size)) {
                FrameLayout(c).apply { addView(badge(c, p.icon, badgeSize, iconSize), Ui.flp(Ui.u(badgeSize), Ui.u(badgeSize), Gravity.CENTER)) }
            }

        /** Le rond d'un programme, de la couleur choisie comme ceux de l'accueil. */
        internal fun badge(c: android.content.Context, icon: Icon.Kind, size: Int, iconSize: Int): View {
            val b = FrameLayout(c)
            val raised = Ui.theme.raisedControls
            b.background = if (raised) Ui.reliefSurface(size / 2f) else Ui.round(Ui.ACCENT, size / 2f)
            b.addView(Icon(c, icon, if (raised) { if (Ui.light) Ui.TEXT2 else Ui.ACCENT_INK } else Ui.ON_ACCENT),
                Ui.flp(Ui.u(iconSize), Ui.u(iconSize), Gravity.CENTER))
            return b
        }

        /** Programmes de l'écran, dans son ordre, pour le robot choisi (Réglages › Cuisson). */
        private val ORDER = listOf(
            Feature.KNEAD, Feature.STEAM, Feature.TOAST, Feature.YOGURT, Feature.CLEANING, Feature.MIXER,
            Feature.SMOOTHIE, Feature.EGGS, Feature.SOUS_VIDE, Feature.SLOW_COOK, Feature.FERMENT, Feature.RICE,
            Feature.KETTLE, Feature.SLICER, Feature.REHEAT, Feature.THICKEN,
        )

        /** Smart programs that fit within existing [SafetyPolicy] limits on Connect (excluding high-speed heated cleaning). */
        private val EMULATED_SMART_FEATURES = setOf(
            Feature.MIXER, Feature.SMOOTHIE, Feature.EGGS, Feature.SOUS_VIDE,
            Feature.SLOW_COOK, Feature.FERMENT, Feature.RICE, Feature.KETTLE,
        )

        fun features(prefs: app.toque.Prefs? = null): List<Feature> {
            val active = RobotProfiles.active
            val emulate = prefs != null && active == RobotProfiles.MC_CONNECT && prefs.emulateSmartPrograms
            return ORDER.filter { active.capabilities.has(it) || (emulate && it in EMULATED_SMART_FEATURES) }
        }

        /**
         * Les programmes du robot dans l'ordre choisi (Réglages › Cuisson et balance) : d'abord ceux de [saved],
         * puis les autres (nouveaux, ou d'un autre robot) à la fin, dans l'ordre d'origine. Un nom inconnu est ignoré.
         */
        fun features(saved: List<String>, prefs: app.toque.Prefs? = null): List<Feature> {
            val base = features(prefs)
            val chosen = saved.mapNotNull { n -> base.firstOrNull { it.name == n } }.distinct()
            return chosen + base.filter { it !in chosen }
        }
    }

    override fun build(): View = if (isSmart) buildGrid() else buildCards()

    // ------------------------------------------------------------------ Smart : la grille

    private lateinit var grid: KnobFocus
    private val tiles = ArrayList<View>()

    private fun buildGrid(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        val columns = if (progs.size > 12) 5 else 4
        val rows = Ui.vertical(c)
        for (from in progs.indices step columns) {
            val row = Ui.horizontal(c, Gravity.CENTER)
            for (i in from until from + columns) {
                val t = progs.getOrNull(i)?.let { tile(it) }
                if (t != null) tiles += t
                row.addView(t ?: View(c), LinearLayout.LayoutParams(0, if (t != null) Ui.MATCH else 1, 1f).apply {
                    if (i > from) leftMargin = Ui.u(10)
                })
            }
            row.minimumHeight = Ui.u(TILE_MIN)
            rows.addView(row, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        }
        // Toute la grille tient à l'écran ; elle défile quand la barre machine prend de la hauteur.
        val scroll = Ui.scroll(c, rows)
        scroll.isFillViewport = true
        root.addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        root.addView(bottomRow(), Ui.lp(t = 12))
        grid = KnobFocus(root, object : KnobFocus.Slots {
            override val size get() = tiles.size
            override fun start() = 0
            override fun usable(i: Int) = true
            override fun mark(i: Int, on: Boolean) {
                KnobFocus.frame(tiles[i], on, 26f)
                if (on) tiles[i].requestRectangleOnScreen(android.graphics.Rect(0, 0, tiles[i].width, tiles[i].height), true)
            }
            override fun activate(i: Int) = open(progs[i])
        })
        return TouchWatch(c) { grid.hide() }.apply { addView(root, Ui.flp()) }
    }

    private fun tile(p: Prog): View {
        val t = Ui.vertical(c, Gravity.CENTER)
        t.background = Ui.pressable(Ui.round(0, 26f), 26f)
        // Les dessins ici, d'un seul style ; la photo attend sur l'écran du programme.
        val box = FrameLayout(c)
        box.addView(badge(c, p.icon, 86, 56), Ui.flp(Ui.u(86), Ui.u(86), Gravity.CENTER))
        t.addView(box, LinearLayout.LayoutParams(Ui.u(100), Ui.u(100)))
        t.addView(Ui.fitText(c, 19f, 13f, Ui.TEXT, Ui.MEDIUM).apply { text = p.name; gravity = Gravity.CENTER }, Ui.lp(Ui.MATCH, Ui.u(26), t = 2))
        t.contentDescription = p.name
        t.isClickable = true
        t.setOnClickListener { open(p) }
        return t
    }

    private fun open(p: Prog) = a.push(ProgramScreen(a, this, p))

    // ------------------------------------------------------------------ Connect : les cartes

    private fun buildCards(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        // 4 cartes par ligne. Jusqu'à 4 programmes, une ligne sur toute la hauteur ; au-delà (le Connect depuis
        // le yaourt, le Smart), des lignes qui défilent.
        val many = progs.size > 4
        val rows = Ui.vertical(c)
        var row = Ui.horizontal(c, Gravity.TOP)
        // La largeur d'une ligne (l'écran moins les marges), pour mesurer ses cartes avant l'affichage.
        val rowWidth = c.resources.displayMetrics.widthPixels - Ui.u(48)
        // Hauteur d'une ligne : celle de sa carte la plus haute, 400 au moins. Une carte grandit avec un réglage
        // de température (sous-vide, mijoter, fermenter), avec le bouton « Recette Lidl » du nettoyage, ou avec
        // un texte plus long dans une autre langue : à hauteur fixe, son bouton « Démarrer » était coupé.
        fun rowHeight(line: LinearLayout): Int {
            line.measure(View.MeasureSpec.makeMeasureSpec(rowWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            return maxOf(Ui.u(400), line.measuredHeight)
        }
        for ((i, p) in progs.withIndex()) {
            if (i > 0 && i % 4 == 0) {
                rows.addView(row, Ui.lp(Ui.MATCH, rowHeight(row), b = 16))
                row = Ui.horizontal(c, Gravity.TOP)
            }
            val card = Ui.vertical(c)
            card.setPadding(Ui.u(22), Ui.u(20), Ui.u(22), Ui.u(20))
            p.card = card
            val badge = FrameLayout(c)
            badge.background = Ui.round(Ui.ACCENT_DIM, 28f)
            badge.addView(Icon(c, p.icon, Ui.ACCENT_INK), Ui.flp(Ui.u(32), Ui.u(32), Gravity.CENTER))
            val head = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
            head.addView(badge, LinearLayout.LayoutParams(Ui.u(56), Ui.u(56)))
            if (i == cleaning) rinseRecipe()?.let { r ->
                // La recette de rinçage du catalogue Lidl, quand elle est synchronisée : à droite de la pastille,
                // pour ne pas allonger la carte (sous le texte, elle poussait « Démarrer » hors de la carte).
                head.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                // Sans icône : le nom doit tenir à côté de la pastille dans toutes les langues.
                head.addView(Ui.button(c, tr("Recette Lidl"), Ui.Style.GHOST, height = 44, textSize = 14f) {
                    a.app.recipes.get(r)?.let { a.push(RecipeScreen(a, it)) }
                }.apply { setPadding(Ui.u(14), 0, Ui.u(14), 0) }, Ui.lp(Ui.WRAP, Ui.WRAP, l = 8))
            }
            card.addView(head, Ui.lp())
            card.addView(Ui.ellipsize(Ui.text(c, p.name, 26f, Ui.TEXT, Ui.MEDIUM)), Ui.lp(t = 14))
            card.addView(Ui.text(c, p.text, 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = 6))
            card.addView(Ui.spacer(c, weight = 1f), LinearLayout.LayoutParams(1, 0, 1f))
            val dur = Ui.horizontal(c)
            val minusBtn = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.MINUS, height = 56) { selected = i; focusedIndex = i; editing = true; bump(p, -1) }
            p.minusIcon = minusBtn.getChildAt(0) as Icon
            dur.addView(minusBtn, Ui.lp(Ui.u(56), Ui.WRAP))
            // Le nombre en grand sur une ligne, l'unité en dessous : les cartes sont étroites à 4 par ligne.
            val gauge = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
            p.value = Ui.fitText(c, 38f, 24f, Ui.TEXT, Ui.LIGHT).apply { gravity = Gravity.CENTER }
            gauge.addView(p.value, Ui.lp(Ui.MATCH, Ui.u(45)))
            p.unit = Ui.fitText(c, 14f, 9f, Ui.TEXT2).apply { gravity = Gravity.CENTER }
            gauge.addView(p.unit, Ui.lp(Ui.MATCH, Ui.u(20), t = 1))
            dur.addView(gauge, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val plusBtn = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 56) { selected = i; focusedIndex = i; editing = true; bump(p, 1) }
            p.plusIcon = plusBtn.getChildAt(0) as Icon
            dur.addView(plusBtn, Ui.lp(Ui.u(56), Ui.WRAP))
            card.addView(dur, Ui.lp(t = 10))
            if (p.maxC > p.minC) {
                // Température exacte (sous-vide, mijoter, fermenter), dans les bornes de l'appli d'origine.
                val t = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
                t.addView(Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.MINUS, height = 48) { selected = i; focusedIndex = i; editing = true; bumpTemp(p, -1) }
                    .apply { setPadding(0, 0, 0, 0) }, Ui.lp(Ui.u(48), Ui.WRAP))
                p.temp = Ui.text(c, "", 20f, Ui.TEXT).apply { gravity = Gravity.CENTER }
                t.addView(p.temp, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                t.addView(Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 48) { selected = i; focusedIndex = i; editing = true; bumpTemp(p, 1) }
                    .apply { setPadding(0, 0, 0, 0) }, Ui.lp(Ui.u(48), Ui.WRAP))
                card.addView(t, Ui.lp(t = 8))
            }
            p.start = Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 66) {
                selected = i
                a.startJob(buildSpec(p))
            }
            card.addView(p.start, Ui.lp(t = 14))
            card.isClickable = true
            card.setOnClickListener { selected = i; focusedIndex = i; editing = true; refresh() }
            row.addView(card, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { if (i % 4 != 3) rightMargin = Ui.u(16) })
        }
        // Dernière ligne incomplète : des places vides gardent la largeur des cartes.
        // Aussi avec 1 à 3 programmes (les autres masqués) : chaque carte garde le quart de la largeur (#132).
        if (progs.size % 4 != 0) for (k in progs.size % 4 until 4)
            row.addView(View(c), LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { if (k < 3) rightMargin = Ui.u(16) })
        if (many) {
            rows.addView(row, Ui.lp(Ui.MATCH, rowHeight(row)))
            val scroll = Ui.scroll(c, rows)
            root.addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            // Ouvert sur un programme d'une ligne plus bas (le nettoyage, en fin de recette) : sa ligne est amenée
            // à l'écran. Sinon la molette lancerait un programme qu'on ne voit pas.
            if (selected >= 4) scroll.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    if (b <= t) return
                    v.removeOnLayoutChangeListener(this)
                    scroll.scrollTo(0, rows.getChildAt(selected / 4).top)
                }
            })
        } else {
            root.addView(row, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        }

        root.addView(bottomRow(), Ui.lp(t = 16))
        refresh()
        return root
    }

    /** Les réglages gardés et le Turbo, sous les programmes. */
    private fun bottomRow(): View {
        val bottom = Ui.horizontal(c)
        presetArea = FrameLayout(c)
        bottom.addView(presetArea, LinearLayout.LayoutParams(0, Ui.u(64), 1f).apply { rightMargin = Ui.u(16) })
        turbo = HoldButton(c, tr("Maintenir pour Turbo"), onDown = {
            a.turboDown(app.toque.core.machine.Accessory.BLADE)
        }, onUp = { a.machine.turboUp() })
        bottom.addView(turbo, Ui.lp(Ui.WRAP, Ui.u(64)))
        return bottom
    }

    /** Retour de la cuisson manuelle : un réglage a pu être gardé, renommé ou supprimé. */
    override fun onShow() {
        renderPresets()
    }

    /** Les réglages gardés de la cuisson manuelle ; l'aide du Turbo tant qu'il n'y en a pas. */
    private fun renderPresets() {
        presetArea.removeAllViews()
        val presets = ManualPresets.decode(a.prefs.manualPresets)
        if (presets.isEmpty()) {
            presetArea.addView(Ui.text(c, tr("Turbo : impulsions à vitesse maximale, sans chauffe, 3 s maximum par appui."), 17f, Ui.TEXT2),
                Ui.flp(Ui.MATCH, Ui.WRAP, Gravity.CENTER_VERTICAL))
            return
        }
        val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        for (p in presets) {
            val b = Ui.vertical(c, Gravity.CENTER_VERTICAL)
            b.setPadding(Ui.u(18), 0, Ui.u(18), 0)
            b.background = Ui.pressable(Ui.round(Ui.SURFACE2, 20f, Ui.STROKE, 1f), 20f)
            b.addView(Ui.text(c, p.name, 18f, Ui.TEXT, Ui.MEDIUM).apply { setSingleLine() })
            b.addView(Ui.text(c, p.machine.summary, 14f, Ui.TEXT2).apply { setSingleLine() })
            b.contentDescription = p.name
            b.isClickable = true
            // Ouvre la cuisson manuelle réglée ainsi : elle ne part que par « Démarrer ».
            b.setOnClickListener { a.push(ManualScreen(a, p.machine, presetName = p.name)) }
            row.addView(b, LinearLayout.LayoutParams(Ui.WRAP, Ui.u(64)).apply { rightMargin = Ui.u(10) })
        }
        presetArea.addView(HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }, Ui.flp())
    }

    /** La recette de rinçage du catalogue Lidl, pour le nettoyage, quand elle est synchronisée. */
    internal fun rinseRecipeFor(p: Prog): String? = if (p.feature == Feature.CLEANING) rinseRecipe() else null

    private fun rinseRecipe(): String? =
        a.app.recipes.index.entries.firstOrNull { Programs.isRinseRecipe(it.title) }?.id

    private fun allowedTemps(p: Prog): List<Int> =
        RobotProfiles.active.capabilities.temperaturesC.filter { it in p.minC..p.maxC }

    private fun bump(p: Prog, dir: Int) {
        step(p, dir)
        refresh()
    }

    private fun bumpTemp(p: Prog, dir: Int) {
        stepTemp(p, dir)
        refresh()
    }

    internal fun step(p: Prog, dir: Int) {
        if (fixedSeconds(p) == null) p.seconds = (p.seconds + dir * p.step).coerceIn(p.min, p.max)
    }

    internal fun stepTemp(p: Prog, dir: Int) {
        val temps = allowedTemps(p)
        if (temps.isNotEmpty()) {
            val idx = temps.indexOf(p.celsius).let { if (it >= 0) it else 0 }
            p.celsius = temps[(idx + dir).coerceIn(0, temps.lastIndex)]
        } else {
            p.celsius = (p.celsius + dir).coerceIn(p.minC, p.maxC)
        }
    }

    internal fun pick(p: Prog, ch: Choice, index: Int) {
        ch.index = index
        p.onChoice(p)
    }

    /** La durée affichée et son unité. */
    internal fun timeText(p: Prog): Pair<String, String> {
        val fixed = fixedSeconds(p)
        val s = fixed ?: p.seconds
        val value = when {
            s < 60 -> s.toString()
            s >= 3600 -> String.format("%d:%02d", s / 3600, s / 60 % 60)
            s % 60 == 0 -> (s / 60).toString()
            else -> String.format("%d:%02d", s / 60, s % 60)
        }
        return value to if (fixed == Programs.LONG_CLEAN_WASH_S) tr("+ chauffe") else if (s < 60) "s" else if (s >= 3600) "h" else "min"
    }

    internal fun buildSpec(p: Prog): JobSpec {
        val raw = p.make(p.seconds * 1000L, p.celsius)
        return if (isConnect) ConnectPrograms.forConnect(raw) else raw
    }

    private fun refresh() {
        for ((i, p) in progs.withIndex()) {
            val (value, unit) = timeText(p)
            p.value.text = value
            p.unit.text = unit
            p.temp?.text = "${p.celsius} °C"
            val isFocused = (i == focusedIndex)
            val isSelected = (i == selected)
            val isEditing = isSelected && editing
            val (strokeColor, strokeWidth) = when {
                isEditing -> Ui.ACCENT_INK to 2.5f
                isFocused -> Ui.TEXT3 to 2.5f
                isSelected -> Ui.ACCENT_INK to 1.5f
                else -> Ui.STROKE to 1f
            }
            p.card.background = Ui.round(if (isEditing) Ui.SURFACE2 else Ui.SURFACE, 26f, strokeColor, strokeWidth)
            p.value.setTextColor(if (isEditing) Ui.ACCENT_INK else Ui.TEXT)
            p.unit.setTextColor(if (isEditing) Ui.ACCENT_INK else Ui.TEXT2)
            val btnFg = if (isEditing) Ui.ACCENT_INK else Ui.TEXT
            p.minusIcon.color = btnFg
            p.plusIcon.color = btnFg
        }
    }

    override fun onSnapshot(s: Snapshot) {
        if (!isSmart) for (p in progs) Ui.setButtonEnabled(p.start, !s.busy)
        turbo.isEnabled = !s.busy || s.turboActive
        turbo.alpha = if (turbo.isEnabled) 1f else 0.35f
    }

    override fun onKnob(delta: Int): Boolean {
        if (isSmart) {
            grid.turn(delta)
            return true
        }
        if (editing) {
            bump(progs[selected], delta)
        } else {
            val next = (focusedIndex + delta).coerceIn(0, progs.size - 1)
            if (next != focusedIndex) {
                focusedIndex = next
                refresh()
            }
        }
        return true
    }

    private fun launchSelected() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastStartMs < 600L) return
        lastStartMs = now
        editing = false
        val p = progs[selected]
        a.startJob(buildSpec(p))
        refresh()
    }

    override fun onKnobPress(): Boolean {
        val s = a.snapshot
        if (s.busy) {
            a.machine.pause { a.refusal(it) }
            editing = false
            if (!isSmart) refresh()
            return true
        }
        if (isSmart) {
            grid.press()
            return true
        }
        if (editing) {
            launchSelected()
        } else {
            selected = focusedIndex
            editing = true
            refresh()
        }
        return true
    }

    override val wantsKnobLongPress: Boolean get() = true

    override fun onKnobDoubleClick(): Boolean {
        if (isSmart) return false
        if (!a.snapshot.busy) {
            selected = focusedIndex
            launchSelected()
            return true
        }
        return false
    }

    override fun onKnobLongPress(): Boolean {
        if (editing) {
            editing = false
            refresh()
            return true
        }
        a.back()
        return true
    }
}
