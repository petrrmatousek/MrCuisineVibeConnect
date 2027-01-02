package app.toque.ui.screens

import app.toque.core.robot.Feature
import app.toque.core.robot.RobotProfiles
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Accessory
import app.toque.core.machine.DurationSteps
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobState
import app.toque.core.machine.Limits
import app.toque.core.machine.ManualLimits
import app.toque.core.machine.ManualSettings
import app.toque.core.machine.SafetyPolicy
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.ManualPreset
import app.toque.core.recipes.ManualPresets
import app.toque.core.recipes.StepSettings
import app.toque.ui.Choices
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.MachineBar
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.TempRing
import app.toque.ui.Ui
import app.toque.ui.ValueKeypad
import app.toque.ui.ValueRow

/**
 * Cuisson manuelle. Les réglages incompatibles sont corrigés à la saisie (vitesse limitée en
 * chauffe, en sens inverse ou avec le fouet) plutôt que refusés au démarrage ; les règles sont
 * celles de [ManualSettings], partagées avec le téléphone.
 *
 * Pendant une cuisson manuelle (en cours, au démarrage ou en pause), les lignes montrent le réglage
 * de la cuisson lu dans l'instantané, qu'il vienne d'ici ou d'un téléphone, sauf pendant une saisie
 * locale le temps que la base l'applique.
 *
 * Avec [onPick], sert à choisir le réglage d'une étape de recette perso : mêmes lignes et mêmes
 * limites de sécurité, mais rien ne démarre ; « Utiliser ce réglage » le renvoie.
 *
 * [presetName] : le réglage gardé ([ManualPresets]) d'où vient [preset] ; une étoile permet alors de le renommer, de le
 * remplacer ou de le supprimer. Sans lui, pas d'étoile : elle passait pour « favoris ».
 */
class ManualScreen(
    a: MainActivity,
    preset: app.toque.core.recipes.StepMachine? = null,
    private var presetName: String? = null,
    private val onPick: ((app.toque.core.recipes.StepMachine) -> Unit)? = null,
) : Screen(a) {
    override val title get() = if (onPick != null) tr("Réglage de l'étape") else presetName ?: JobKind.MANUAL.label

    /** Températures du robot choisi (le Smart a 40 °C en plus) ; chauffe sans mélange seulement s'il la sait faire. */
    private val caps = RobotProfiles.active.capabilities
    // Le même départ que l'éditeur d'étape du téléphone (StepSettings.manualStart) : température de la
    // table juste en dessous, vitesse 0 seulement avec une température et si le robot le permet.
    private val manualLimits = ManualLimits(temperaturesC = caps.temperaturesC, heatNoStir = caps.has(Feature.HEAT_NO_STIR),
        durationSteps = DurationSteps.of(a.prefs.durationSteps))
    /** Pendant un yaourt suivi ici : sa durée maximale (12 h), sinon toucher un réglage le ramènerait à 99 min. */
    private val fermentLimits = manualLimits.copy(maxSeconds = (Limits.MAX_MS_FERMENT / 1000).toInt())
    // Sans réglage demandé, l'écran s'ouvre sur le plus doux : vitesse 1 en sens inverse (le côté émoussé de la lame).
    private var set = app.toque.core.recipes.StepSettings.manualStart(
        preset ?: if (onPick == null && caps.reverse) app.toque.core.recipes.StepMachine(speed = 1, reverse = true) else null, manualLimits)
    /** Réglage d'ouverture, pour le remettre après une cuisson manuelle. */
    private val initialSet = set
    private val seconds get() = set.seconds
    private val tempLevel get() = set.tempLevel
    /** °C réglés (40 °C sur le Smart compris) ; 0 = sans chauffe. */
    private val tempC get() = set.tempC
    /** Smart, 40 °C : niveau de sa table ; null sinon. */
    private val smartLevel get() = set.smartLevel
    private val speed get() = set.speed
    private val reverse get() = set.reverse
    private val accessory get() = set.accessory
    private var selected = 0

    private lateinit var timeRow: ValueRow
    private lateinit var tempRow: ValueRow
    private lateinit var speedRow: ValueRow
    private lateinit var dirs: List<Pair<Boolean, TextView>>
    private lateinit var accs: List<Pair<Accessory, TextView>>
    private lateinit var ring: TempRing
    private lateinit var weight: TextView
    private lateinit var startBtn: LinearLayout
    /** Programme en cours ou en pause : Pause (ou reprise) et Stop, à la place de « Démarrer ». */
    private lateinit var jobRow: LinearLayout
    private lateinit var pauseBtn: LinearLayout
    private lateinit var stopBtn: LinearLayout
    /** Programme terminé ou arrêté : « OK » l'efface, à côté de « Démarrer ». */
    private lateinit var okBtn: LinearLayout
    private lateinit var warmBtn: LinearLayout
    /** « En cours · fin 19:42 », « En pause », « Terminé »… */
    private lateinit var status: TextView
    private val timeFormat = android.text.format.DateFormat.getTimeFormat(a)
    private lateinit var star: View
    private lateinit var hint: TextView
    private lateinit var turbo: HoldButton
    private var live = false
    private var wasLive = false
    /** Le snapshot précédent portait une cuisson manuelle terminée (FINISHED). */
    private var wasEnded = false
    /** Cuisson manuelle à une phase en cours, au démarrage ou en pause : les lignes la suivent et la règlent. */
    private var following = false
    private var wasFollowing = false
    /** La cuisson suivie a été lancée par cet écran (sinon, sa durée totale devient la durée réglée à la fin). */
    private var startedHere = false
    private var pendingEdit = false
    private var timeEdited = false
    /** Réglages touchés ici depuis le dernier envoi : seuls ceux-là partent (un réglage venu d'un téléphone n'est pas écrasé). */
    private var touchedTemp = false
    private var touchedSpeed = false
    private var touchedDir = false
    private var configuredSeconds = seconds
    private val pushLive = Runnable { sendAdjust() }
    /** Jusqu'à cette heure, lignes et anneau montrent le réglage fait ici plutôt que celui de la cuisson en cours. */
    private var ownTargetUntil = 0L

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        // Une seule carte, comme un programme ouvert : à gauche ce que le robot mesure, à droite ce qu'on règle.
        val card = Ui.card(c, 28f)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(Ui.u(28), 0, Ui.u(34), 0)
        card.addView(measures(), LinearLayout.LayoutParams(Ui.u(312), Ui.MATCH).apply { rightMargin = Ui.u(40) })
        card.addView(settings(), LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        root.addView(card, Ui.lp(h = Ui.MATCH))
        refresh()
        return root
    }

    /** L'anneau de température, l'état de la cuisson et la balance ; en bas, Turbo, qui ne bouge jamais. */
    private fun measures(): View {
        val col = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        // Turbo (64) est centré sur « Démarrer » (76), de l'autre côté de la carte.
        col.setPadding(0, Ui.u(20), 0, Ui.u(26))
        ring = TempRing(c)
        col.addView(ring, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        status = Ui.text(c, "", 20f, Ui.TEXT2, Ui.MEDIUM).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        col.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP, t = 2))
        weight = Ui.text(c, "", 18f, Ui.TEXT2)
        weight.setPadding(Ui.u(16), Ui.u(6), Ui.u(16), Ui.u(6))
        weight.background = Ui.pressable(Ui.round(0, 18f), 18f)
        weight.setOnClickListener { a.push(ScaleScreen(a)) }
        col.addView(weight, Ui.lp(Ui.WRAP, Ui.WRAP, t = 2))
        hint = Ui.text(c, "", 16f, Ui.WARN).apply { gravity = Gravity.CENTER }
        col.addView(hint, Ui.lp(Ui.MATCH, Ui.WRAP, t = 2))
        warmBtn = Ui.button(c, tr("Garder au chaud"), Ui.Style.SECONDARY, Icon.Kind.THERMO, height = 64, textSize = 18f) { a.keepWarm() }
        warmBtn.visibility = View.GONE
        col.addView(warmBtn, Ui.lp(Ui.MATCH, Ui.WRAP, t = 8))
        val tools = Ui.horizontal(c)
        turbo = HoldButton(c, "Turbo", onDown = { a.turboDown(accessory) }, onUp = { a.machine.turboUp() })
        tools.addView(turbo, LinearLayout.LayoutParams(0, Ui.u(64), 1f))
        star = FrameLayout(c).apply {
            addView(Icon(c, Icon.Kind.STAR_FILLED, Ui.ACCENT), Ui.flp(Ui.u(28), Ui.u(28), Gravity.CENTER))
            background = Ui.pressable(Ui.round(Ui.SURFACE3, 32f), 32f)
            contentDescription = tr("Garder ce réglage")
            isClickable = true
            setOnClickListener { keepPreset() }
            visibility = if (presetName == null) View.GONE else View.VISIBLE
        }
        tools.addView(star, LinearLayout.LayoutParams(Ui.u(64), Ui.u(64)).apply { leftMargin = Ui.u(10) })
        // Le réglage d'une étape de recette : rien ne tourne d'ici et rien n'est gardé.
        if (onPick != null) tools.visibility = View.GONE
        col.addView(tools, Ui.lp(Ui.MATCH, Ui.WRAP, t = 10))
        return col
    }

    /** Une ligne par réglage, le sens et l'accessoire, puis « Démarrer » (ou Pause et Stop pendant la cuisson). */
    private fun settings(): View {
        val col = Ui.vertical(c)
        col.setPadding(0, Ui.u(20), 0, Ui.u(20))
        timeRow = ValueRow(c, tr("Durée"), tr("Durée") + " ") { change(0, it) }
        tempRow = ValueRow(c, tr("Température"), tr("Température") + " ") { change(1, it) }
        speedRow = ValueRow(c, tr("Vitesse"), tr("Vitesse") + " ") { change(2, it) }
        for ((i, row) in listOf(timeRow, tempRow, speedRow).withIndex()) {
            row.onSelect = { selected = i; refresh() }
            row.onEdit = { typeValue(i) }
            // Les lignes se partagent la hauteur : plus serrées quand la barre d'un autre programme est là.
            row.setPadding(0, 0, 0, 0)
            col.addView(row, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            col.addView(Ui.divider(c))
        }
        val options = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        options.setPadding(0, Ui.u(14), 0, 0)
        dirs = listOf(false to tr("Sens normal"), true to tr("Inverse")).map { (r, label) -> r to Choices.add(options, label, 1.4f) { setReverse(r) } }
        options.addView(View(c).apply { setBackgroundColor(Ui.TEXT3); alpha = 0.35f },
            LinearLayout.LayoutParams(maxOf(1, Ui.u(1.5f)), Ui.u(28)).apply { leftMargin = Ui.u(12); rightMargin = Ui.u(12) })
        accs = listOf(Accessory.BLADE, Accessory.WHISK).map { it to Choices.add(options, it.label) { setAccessory(it) } }
        col.addView(options, Ui.lp())

        val bottom = Ui.horizontal(c)
        okBtn = Ui.button(c, "OK", Ui.Style.SECONDARY, Icon.Kind.CHECK, height = 76, textSize = 20f) { a.machine.clearFinished() }
        okBtn.visibility = View.GONE
        bottom.addView(okBtn, LinearLayout.LayoutParams(Ui.u(150), Ui.WRAP).apply { rightMargin = Ui.u(12) })
        startBtn = if (onPick != null) Ui.button(c, tr("Utiliser ce réglage"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 76, textSize = 23f) { start() }
        else Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 76, textSize = 25f) { start() }
        bottom.addView(startBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        jobRow = Ui.horizontal(c)
        pauseBtn = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PAUSE, height = 76, textSize = 28f) { a.pauseOrResume(a.snapshot) }
        stopBtn = Ui.button(c, "", Ui.Style.DANGER, Icon.Kind.STOP, height = 76, textSize = 28f) { a.machine.stop() }
        stopBtn.contentDescription = tr("Arrêter")
        jobRow.addView(pauseBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(12) })
        jobRow.addView(stopBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        jobRow.visibility = View.GONE
        bottom.addView(jobRow, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        col.addView(bottom, Ui.lp(t = 18))
        return col
    }

    private fun change(card: Int, dir: Int) = applyEdit(card, set.change(card, dir))

    /**
     * Le pavé numérique d'une ligne déjà choisie (0 durée, 1 température, 2 vitesse) : la valeur tapée est
     * ramenée dans les règles de la molette, chaque correction dite par un message, puis suit le même chemin.
     */
    private fun typeValue(card: Int) {
        when (card) {
            0 -> ValueKeypad.time(a, seconds, set.limits.minSeconds, set.maxSeconds) { applyEdit(0, set.withSeconds(it)) }
            1 -> ValueKeypad.temperature(a, set.tempC, set.limits.temperaturesC.first(), set.limits.temperaturesC.last()) {
                applyEdit(1, set.withTypedCelsius(it))
            }
            else -> ValueKeypad.speed(a, speed, set.speedRange) { applyEdit(2, set.withTypedSpeed(it)) }
        }
    }

    private fun applyEdit(card: Int, e: ManualSettings.Edit) {
        val s = a.snapshot
        val old = set
        set = e.settings
        for (m in e.messages) a.toast(m)
        val liveEdit = following && s.kind?.name == "MANUAL"
        if (liveEdit) {
            if (card == 0) timeEdited = true
            if (set.tempLevel != old.tempLevel || set.smartLevel != old.smartLevel) touchedTemp = true
            if (set.speed != old.speed) touchedSpeed = true
            pendingEdit = true
            // Le temps que la base applique le réglage et le renvoie dans son état.
            ownTargetUntil = SystemClock.uptimeMillis() + 1_500
        }
        refresh()
        if (liveEdit) {
            view.removeCallbacks(pushLive)
            view.postDelayed(pushLive, 350)
        }
    }

    private fun setReverse(r: Boolean) {
        val e = set.withReverse(r) ?: return // sans mélange, pas de sens de rotation
        val old = set
        set = e.settings
        for (m in e.messages) a.toast(m)
        refresh()
        if (following) {
            touchedDir = true
            if (set.speed != old.speed) touchedSpeed = true
            pendingEdit = true
            ownTargetUntil = SystemClock.uptimeMillis() + 1_500
            view.removeCallbacks(pushLive)
            view.postDelayed(pushLive, 200)
        }
    }

    private fun setAccessory(acc: Accessory) {
        // L'accessoire d'une cuisson lancée ne se change pas.
        if (live || following) return
        val e = set.withAccessory(acc)
        set = e.settings
        for (m in e.messages) a.toast(m)
        refresh()
    }

    // ------------------------------------------------------------------ réglages gardés

    /** Le réglage affiché, avec sa durée entière (pendant une cuisson, la ligne Durée montre le temps restant). */
    private fun shownPreset() = StepSettings.manualPicked(if (following) set.copy(seconds = configuredSeconds) else set)

    /** Nom du réglage à garder ; sur un réglage déjà gardé, le remplace, le renomme ou le supprime. */
    private fun keepPreset() {
        val machine = shownPreset()
        val opened = presetName
        val input = EditText(a).apply {
            setText(opened.orEmpty())
            setSelection(text.length)
            hint = tr("Nom, par exemple : Porridge")
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.uf(21f))
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.TEXT3)
            background = Ui.round(Ui.SURFACE, 16f, Ui.STROKE, 1f)
            setPadding(Ui.u(16), Ui.u(12), Ui.u(16), Ui.u(12))
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(ManualPresets.MAX_NAME))
            contentDescription = tr("Nom du réglage")
        }
        fun save() {
            val name = ManualPresets.cleanName(input.text.toString())
            if (name.isEmpty()) { a.toast(tr("Donnez un nom à ce réglage."), Ui.WARN); return }
            val all = ManualPresets.decode(a.prefs.manualPresets)
            fun store() {
                val next = ManualPresets.with(all, ManualPreset(name, machine), opened)
                if (next == null) { a.toast(tr("%d réglages au plus : supprimez-en un d'abord.", ManualPresets.MAX), Ui.WARN); return }
                a.prefs.manualPresets = ManualPresets.encode(next)
                a.closeOverlay()
                showPreset(name)
                a.toast(tr("Réglage gardé : il est dans Programmes, en bas."))
            }
            // Un autre réglage porte déjà ce nom : jamais remplacé sans le demander.
            if (!name.equals(opened, ignoreCase = true) && ManualPresets.find(all, name) != null)
                a.confirm(tr("Remplacer ce réglage ?"), tr("Un réglage gardé s'appelle déjà « %s ».", name), tr("Remplacer")) { store() }
            else store()
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { save(); true } else false
        }
        val row = Ui.horizontal(a, Gravity.CENTER_VERTICAL)
        if (opened != null) row.addView(Ui.button(a, tr("Supprimer"), Ui.Style.GHOST, Icon.Kind.TRASH, height = 50, textSize = 17f) {
            a.prefs.manualPresets = ManualPresets.encode(ManualPresets.without(ManualPresets.decode(a.prefs.manualPresets), opened))
            a.closeOverlay()
            showPreset(null)
        })
        row.addView(Ui.spacer(a, weight = 1f), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(Ui.button(a, tr("Annuler"), Ui.Style.GHOST, height = 50, textSize = 17f) { a.closeOverlay() })
        row.addView(Ui.spacer(a, w = 12))
        row.addView(Ui.button(a, tr("Enregistrer"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 50, textSize = 17f) { save() })
        Ui.showInputOverlay(a, tr("Garder ce réglage"), input) {
            addView(Ui.text(a, machine.summary, 18f, Ui.TEXT2), Ui.lp(t = 4))
            addView(input, Ui.lp(t = 8, b = 10))
            addView(row)
        }
    }

    private fun showPreset(name: String?) {
        presetName = name
        star.visibility = if (name == null) View.GONE else View.VISIBLE
        a.refreshTitle()
    }

    private fun spec(hot: Boolean = false) = set.spec(hot)

    private fun start() {
        onPick?.let { pick ->
            pick(app.toque.core.recipes.StepSettings.manualPicked(set))
            a.back()
            return
        }
        val s = a.snapshot
        if (s.state == JobState.PAUSED && s.kind?.name == "MANUAL") {
            a.machine.resume(s.hotBlendConfirmed) { a.refusal(it) }
            return
        }
        configuredSeconds = seconds
        startedHere = true
        a.startJob(spec()) { v -> if (!v.ok) startedHere = false }
    }

    private fun sendAdjust() {
        pendingEdit = false
        val s = a.snapshot
        if (!s.jobActive || s.kind?.name != "MANUAL") return
        // Seuls les réglages touchés ici partent ; la durée n'est renvoyée que si elle a été modifiée :
        // changer la vitesse ne relance pas le minuteur.
        val total: Long? = if (timeEdited) s.elapsedMs + seconds * 1000L else null
        val sp = if (touchedSpeed) speed else null
        val tl = if (touchedTemp) tempLevel else null
        val rv = if (touchedDir) reverse else null
        timeEdited = false
        touchedSpeed = false
        touchedTemp = false
        touchedDir = false
        if (sp == null && tl == null && rv == null && total == null) return
        // Smart, 40 °C : le niveau de sa table part avec la température.
        val sl = if (tl != null) smartLevel else null
        // L'instantané qui suivra la réponse porte le réglage : les lignes l'attendent encore un peu.
        ownTargetUntil = maxOf(ownTargetUntil, SystemClock.uptimeMillis() + 1_500)
        a.machine.adjust(sp, tl, rv, total, s.hotBlendConfirmed, sl) { v ->
            if (!v.ok && v.has(SafetyPolicy.HOT_BLEND)) {
                // La confirmation envoie le réglage demandé à l'ouverture de la fenêtre, quoi qu'il arrive entre-temps.
                val shown = sp ?: a.snapshot.jobSpeed
                val q = if (RobotProfiles.active.capabilities.measuresTemperature) tr("Le bol est à %d °C. Passer à la vitesse %d ?", a.snapshot.actualTempC, shown)
                    else tr("Ce robot ne mesure pas toujours la température du bol : Toque considère le contenu comme chaud. Passer à la vitesse %d ?", shown)
                a.confirmForJob(tr("Contenu chaud"), q, tr("Confirmer")) {
                    a.machine.adjust(sp, tl, rv, total, true, sl) { a.refusal(it) }
                }
                resync()
            } else {
                a.refusal(v)
                if (!v.ok) resync()
            }
        }
    }

    /** Refus : les lignes reprennent aussitôt le réglage de la cuisson. */
    private fun resync() {
        if (pendingEdit) return
        ownTargetUntil = 0L
        onSnapshot(a.snapshot)
    }

    private fun refresh() {
        timeRow.set(Ui.clock(seconds * 1000L))
        if (tempLevel == 0) tempRow.set("—") else tempRow.set("$tempC", "°C")
        speedRow.set("$speed")
        timeRow.choose(selected == 0)
        tempRow.choose(selected == 1)
        speedRow.choose(selected == 2)

        for ((r, t) in dirs) {
            Choices.paint(t, r == reverse)
            t.alpha = if (speed == 0) 0.35f else 1f
        }
        for ((acc, t) in accs) Choices.paint(t, acc == accessory)

        // Pour une étape de recette, le bol d'aujourd'hui ne compte pas.
        val bowl = if (onPick == null && a.snapshot.hasSample) a.snapshot.actualTempC else null
        val v = SafetyPolicy.checkJob(spec(), bowl).filter { it.code != SafetyPolicy.HOT_BLEND }
        hint.text = v.firstOrNull()?.message ?: if (onPick == null && a.snapshot.hot && speed >= 4) tr("Contenu chaud : confirmation demandée") else idleHint()
        Ui.setButtonEnabled(startBtn, v.isEmpty())
        showRing(a.snapshot)
    }

    /**
     * Anneau : température mesurée et repère de consigne. Le repère suit la ligne Température dès
     * l'appui, sans attendre la prochaine trame de la base (jusqu'à une seconde au repos) ; en
     * cuisson, il revient à la consigne du programme une fois le réglage appliqué.
     */
    private fun showRing(s: Snapshot) {
        val editing = pendingEdit || SystemClock.uptimeMillis() < ownTargetUntil
        // °C exacts du programme (40 °C sur le Smart), pas le niveau de Toque juste en dessous.
        val target = if (s.jobActive && s.jobTempLevel > 0 && !editing) s.jobTempC else tempC
        ring.set(if (s.hasSample) s.actualTempC else 0, target, s.speedLevel)
    }

    override fun onSnapshot(s: Snapshot) {
        showRing(s)
        weight.text = when {
            !s.hasSample -> tr("Base non connectée")
            s.weightMissing -> tr("Balance : —")
            else -> tr("Balance : %d g", s.weightG)
        }
        if (onPick != null) return
        val ended = s.kind?.name == "MANUAL" && (s.state == JobState.FINISHED || s.state == JobState.ABORTED)
        if (wasEnded && s.kind == null) {
            if (a.prefs.resetManualAfterCook) {
                set = initialSet.copy(limits = manualLimits)
                refresh()
            }
        }
        wasEnded = ended
        val manualJob = s.kind?.name == "MANUAL" && (s.state == JobState.RUNNING || s.state == JobState.STARTING || s.state == JobState.PAUSED)
        live = manualJob && s.state != JobState.PAUSED
        following = manualJob && s.phaseCount == 1
        tempRow.repeatEnabled = !live
        speedRow.repeatEnabled = !live
        val editing = pendingEdit || SystemClock.uptimeMillis() < ownTargetUntil
        if (following && !editing) {
            // Le réglage de la cuisson, d'où qu'il vienne (cet écran, un téléphone) ; la ligne Durée
            // affiche le temps restant.
            val remaining = ((s.remainingMs + 999) / 1000).toInt().coerceAtLeast(1)
            val acc = runCatching { Accessory.valueOf(s.accessory) }.getOrElse { accessory }
            val job = set.copy(seconds = remaining, speed = s.jobSpeed, reverse = s.jobReverse, accessory = acc,
                limits = if (s.jobFerment) fermentLimits else manualLimits)
                .withCelsius(if (s.jobTempLevel > 0) s.jobTempC else 0)
            if (!startedHere) configuredSeconds = (s.totalMs / 1000).toInt().coerceIn(ManualLimits.MIN_SECONDS, job.maxSeconds)
            if (job != set || !wasFollowing) {
                val onlyTime = job.copy(seconds = seconds) == set
                set = job
                if (onlyTime) timeRow.set(Ui.clock(seconds * 1000L)) else refresh()
            }
        }
        if (wasLive && !live && !manualJob) {
            set = set.copy(seconds = configuredSeconds.coerceAtMost(manualLimits.maxSeconds), limits = manualLimits)
            refresh()
        }
        if (wasFollowing && !following) startedHere = false
        wasLive = live
        wasFollowing = following
        val busy = s.busy
        showJobButtons(s)
        // En pause aussi : la reprise a son bouton (ou la barre du bas pour un autre programme) et la molette.
        startBtn.visibility = if (busy) View.GONE else View.VISIBLE
        turbo.isEnabled = !busy || s.turboActive
        turbo.alpha = if (turbo.isEnabled) 1f else 0.35f
        if (live) hint.text = tr("Réglages appliqués en direct")
        else if (!busy) refreshHintOnly()
    }

    /**
     * Une cuisson manuelle se commande ici : temps, vitesse et température sont déjà sur ses lignes, la barre du bas ne
     * ferait que les répéter. Un autre programme, plusieurs phases ou une alerte gardent la barre. Turbo : le bouton Stop
     * remplace la barre, l'écran ne bouge pas sous le doigt.
     */
    override fun controlsJob(s: Snapshot): Boolean = onPick == null && !s.hasFault &&
        (s.turboActive || s.jobActive && s.jobKind == JobKind.MANUAL.name && s.phaseCount == 1)

    private fun showJobButtons(s: Snapshot) {
        val mine = controlsJob(s)
        val ended = s.state == JobState.FINISHED || s.state == JobState.ABORTED
        val running = mine && (s.turboActive || !ended)
        jobRow.visibility = if (running) View.VISIBLE else View.GONE
        pauseBtn.visibility = if (s.turboActive) View.GONE else View.VISIBLE
        val paused = s.state == JobState.PAUSED
        (pauseBtn.getChildAt(0) as Icon).set(if (paused) Icon.Kind.PLAY else Icon.Kind.PAUSE)
        pauseBtn.contentDescription = if (paused) tr("Reprendre") else tr("Pause")
        val done = mine && ended && !s.turboActive
        okBtn.visibility = if (done) View.VISIBLE else View.GONE
        warmBtn.visibility = if (mine && MachineBar.offersKeepWarm(s, a.guiding)) View.VISIBLE else View.GONE
        status.visibility = if (mine) View.VISIBLE else View.GONE
        if (!mine) return
        Ui.setText(status, if (s.turboActive) tr("Relâchez pour arrêter") else MachineBar.stateText(s) + endTime(s))
        val col = if (s.turboActive) Ui.TEXT2 else MachineBar.stateColor(s.state)
        if (status.currentTextColor != col) status.setTextColor(col)
    }

    /** « · fin 19:42 » : seulement quand le temps décompte vraiment et que l'horloge du robot est réglée. */
    private fun endTime(s: Snapshot): String =
        if (s.state != JobState.RUNNING || s.waitingStop || s.remainingMs <= 0 || !app.toque.TimeSync.plausible()) ""
        else " · " + tr("fin %s", timeFormat.format(java.util.Date(System.currentTimeMillis() + s.remainingMs)))

    private fun refreshHintOnly() {
        val v = SafetyPolicy.checkJob(spec(), if (a.snapshot.hasSample) a.snapshot.actualTempC else null)
            .filter { it.code != SafetyPolicy.HOT_BLEND }
        hint.text = v.firstOrNull()?.message ?: if (a.snapshot.hot && speed >= 4) tr("Contenu chaud : confirmation demandée") else idleHint()
    }

    /** Rappel affiché quand rien ne s'oppose au démarrage : sans mélange, rien ne décolle le fond du bol. */
    private fun idleHint(): String = if (speed == 0 && tempLevel > 0) tr("Sans mélange : surveillez la cuisson") else ""

    override fun onKnob(delta: Int): Boolean {
        change(selected, delta)
        return true
    }

    override fun onKnobPress(): Boolean {
        if (onPick != null) { start(); return true }
        val s = a.snapshot
        when (s.state) {
            JobState.RUNNING -> a.machine.pause { a.refusal(it) }
            // Le bouton OK du robot efface un programme terminé ou arrêté ; le reset du réglage
            // se fait ensuite sur l'instantané sans programme (voir onSnapshot).
            JobState.FINISHED, JobState.ABORTED -> a.machine.clearFinished()
            else -> start()
        }
        return true
    }
}
