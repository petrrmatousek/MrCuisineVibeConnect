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
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.MachineBar
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.TempRing
import app.toque.ui.Ui
import app.toque.ui.ValueCard
import app.toque.ui.ValueKeypad

/**
 * Cuisson manuelle. Les réglages incompatibles sont corrigés à la saisie (vitesse limitée en
 * chauffe, en sens inverse ou avec le fouet) plutôt que refusés au démarrage ; les règles sont
 * celles de [ManualSettings], partagées avec le téléphone.
 *
 * Pendant une cuisson manuelle (en cours, au démarrage ou en pause), les cartes montrent le réglage
 * de la cuisson lu dans l'instantané, qu'il vienne d'ici ou d'un téléphone, sauf pendant une saisie
 * locale le temps que la base l'applique.
 *
 * Avec [onPick], sert à choisir le réglage d'une étape de recette perso : mêmes cartes et mêmes
 * limites de sécurité, mais rien ne démarre ; « Utiliser ce réglage » le renvoie.
 *
 * L'étoile garde le réglage sous un nom ([ManualPresets]) ; [presetName] : le réglage gardé d'où vient [preset].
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

    private lateinit var timeCard: ValueCard
    private lateinit var tempCard: ValueCard
    private lateinit var speedCard: ValueCard
    private lateinit var dirRow: LinearLayout
    private lateinit var accRow: LinearLayout
    private lateinit var ring: TempRing
    private lateinit var weight: TextView
    private lateinit var startBtn: LinearLayout
    /** Programme en cours ou en pause : Pause (ou reprise) et Stop, à la place de « Démarrer ». */
    private lateinit var jobRow: LinearLayout
    private lateinit var pauseBtn: LinearLayout
    private lateinit var stopBtn: LinearLayout
    /** Programme terminé ou arrêté : « OK » l'efface ; il prend la place de « Balance » jusque-là. */
    private lateinit var okBtn: LinearLayout
    private lateinit var balanceBtn: LinearLayout
    private lateinit var warmBtn: LinearLayout
    /** « En cours · fin 19:42 », « En pause », « Terminé »… */
    private lateinit var status: TextView
    private val timeFormat = android.text.format.DateFormat.getTimeFormat(a)
    private lateinit var star: Icon
    private lateinit var hint: TextView
    private lateinit var turbo: HoldButton
    private var live = false
    private var wasLive = false
    /** Le snapshot précédent portait une cuisson manuelle terminée (FINISHED). */
    private var wasEnded = false
    /** Cuisson manuelle à une phase en cours, au démarrage ou en pause : les cartes la suivent et la règlent. */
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
    /** Jusqu'à cette heure, cartes et anneau montrent le réglage fait ici plutôt que celui de la cuisson en cours. */
    private var ownTargetUntil = 0L

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(8), Ui.u(24), Ui.u(20))
        val left = Ui.vertical(c)
        val cards = Ui.horizontal(c)
        timeCard = ValueCard(c, tr("Durée"), Icon.Kind.CLOCK)
        tempCard = ValueCard(c, tr("Température"), Icon.Kind.THERMO)
        speedCard = ValueCard(c, tr("Vitesse"), Icon.Kind.SPEED)
        val all = listOf(timeCard, tempCard, speedCard)
        for ((i, card) in all.withIndex()) {
            card.onSelect = { selected = i; refresh() }
            card.onMinus = { change(i, -1) }
            card.onPlus = { change(i, 1) }
            card.onEdit = { typeValue(i) }
            cards.addView(card, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { if (i < 2) rightMargin = Ui.u(14) })
        }
        left.addView(cards, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        val options = Ui.horizontal(c)
        dirRow = Ui.horizontal(c)
        accRow = Ui.horizontal(c)
        options.addView(dirRow)
        options.addView(Ui.spacer(c, w = 12))
        options.addView(accRow)
        options.addView(Ui.spacer(c, weight = 1f), LinearLayout.LayoutParams(0, 1, 1f))
        turbo = HoldButton(c, "Turbo", onDown = {
            a.turboDown(accessory)
        }, onUp = { a.machine.turboUp() })
        options.addView(turbo, Ui.lp(Ui.WRAP, Ui.u(64)))
        if (onPick != null) turbo.visibility = View.GONE
        left.addView(options, Ui.lp(Ui.MATCH, Ui.WRAP, t = 16))
        root.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(20) })

        val right = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        right.background = if (Ui.theme.raisedControls) Ui.reliefSurface(26f) else Ui.round(Ui.SURFACE, 26f)
        if (Ui.theme.raisedControls) right.elevation = Ui.uf(Ui.theme.cardElevation)
        right.setPadding(Ui.u(18), Ui.u(14), Ui.u(18), Ui.u(18))
        ring = TempRing(c)
        right.addView(ring, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        status = Ui.text(c, "", 20f, Ui.TEXT2, Ui.MEDIUM).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        right.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP, t = 2))
        weight = Ui.text(c, "", 18f, Ui.TEXT2)
        right.addView(weight, Ui.lp(Ui.WRAP, Ui.WRAP, t = 2))
        hint = Ui.text(c, "", 16f, Ui.WARN).apply { gravity = Gravity.CENTER }
        right.addView(hint, Ui.lp(Ui.MATCH, Ui.WRAP, t = 8))
        balanceBtn = Ui.button(c, tr("Balance"), Ui.Style.SECONDARY, Icon.Kind.SCALE, height = 64, textSize = 18f) { a.push(ScaleScreen(a)) }
        val tools = Ui.horizontal(c)
        tools.addView(balanceBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        okBtn = Ui.button(c, "OK", Ui.Style.SECONDARY, Icon.Kind.CHECK, height = 64, textSize = 18f) { a.machine.clearFinished() }
        okBtn.visibility = View.GONE
        tools.addView(okBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        star = Icon(c, if (presetName == null) Icon.Kind.STAR else Icon.Kind.STAR_FILLED, if (presetName == null) Ui.TEXT else Ui.ACCENT)
        if (onPick == null) tools.addView(FrameLayout(c).apply {
            addView(star, Ui.flp(Ui.u(28), Ui.u(28), Gravity.CENTER))
            background = Ui.pressable(Ui.round(Ui.SURFACE3, 32f), 32f)
            contentDescription = tr("Garder ce réglage")
            isClickable = true
            setOnClickListener { keepPreset() }
        }, LinearLayout.LayoutParams(Ui.u(64), Ui.u(64)).apply { leftMargin = Ui.u(8) })
        right.addView(tools, Ui.lp(Ui.MATCH, Ui.WRAP, t = 8))
        startBtn = if (onPick != null) Ui.button(c, tr("Utiliser ce réglage"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 80, textSize = 22f) { start() }
        else Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 80, textSize = 24f) { start() }
        warmBtn = Ui.button(c, tr("Garder au chaud"), Ui.Style.SECONDARY, Icon.Kind.THERMO, height = 64, textSize = 18f) { a.keepWarm() }
        warmBtn.visibility = View.GONE
        right.addView(warmBtn, Ui.lp(Ui.MATCH, Ui.WRAP, t = 8))
        jobRow = Ui.horizontal(c)
        pauseBtn = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PAUSE, height = 80, textSize = 28f) { a.pauseOrResume(a.snapshot) }
        stopBtn = Ui.button(c, "", Ui.Style.DANGER, Icon.Kind.STOP, height = 80, textSize = 28f) { a.machine.stop() }
        stopBtn.contentDescription = tr("Arrêter")
        jobRow.addView(pauseBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(10) })
        jobRow.addView(stopBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        jobRow.visibility = View.GONE
        right.addView(jobRow, Ui.lp(Ui.MATCH, Ui.WRAP, t = 12))
        right.addView(startBtn, Ui.lp(Ui.MATCH, Ui.WRAP, t = 12))
        root.addView(right, LinearLayout.LayoutParams(Ui.u(300), Ui.MATCH))
        refresh()
        return root
    }

    private fun change(card: Int, dir: Int) = applyEdit(card, set.change(card, dir))

    /**
     * Le pavé numérique d'une carte déjà choisie (0 durée, 1 température, 2 vitesse) : la valeur tapée est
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

    /** Le réglage affiché, avec sa durée entière (pendant une cuisson, la carte Durée montre le temps restant). */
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
        star.kind = if (name == null) Icon.Kind.STAR else Icon.Kind.STAR_FILLED
        star.color = if (name == null) Ui.TEXT else Ui.ACCENT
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
        // L'instantané qui suivra la réponse porte le réglage : les cartes l'attendent encore un peu.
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

    /** Refus : les cartes reprennent aussitôt le réglage de la cuisson. */
    private fun resync() {
        if (pendingEdit) return
        ownTargetUntil = 0L
        onSnapshot(a.snapshot)
    }

    private fun refresh() {
        val maxS = if (speed > 6) "max 15 min" else "max 99 min"
        timeCard.set(Ui.clock(seconds * 1000L), "", if (live && !pendingEdit) tr("restant") else maxS)
        if (tempLevel == 0) tempCard.set("—", "", tr("Sans chauffe"), Ui.TEXT2)
        else {
            val t = tempC
            tempCard.set("$t", "°C", if (t >= 100) tr("Ébullition") else if (t >= 60) tr("Cuisson") else tr("Tiédir"), Ui.tempColor(t))
        }
        speedCard.set("$speed", "", when (speed) {
            0 -> tr("Sans mélange")
            1 -> tr("Mijoter")
            2, 3 -> tr("Mélanger")
            in 4..6 -> tr("Hacher")
            else -> tr("Mixer")
        } + if (reverse && speed > 0) " · " + tr("inverse") else "")
        timeCard.select(selected == 0)
        tempCard.select(selected == 1)
        speedCard.select(selected == 2)

        dirRow.removeAllViews()
        dirRow.alpha = if (speed == 0) 0.35f else 1f
        dirRow.addView(Ui.segments(c, listOf(tr("Sens normal"), tr("Inverse")), if (reverse) 1 else 0) { setReverse(it == 1) })
        accRow.removeAllViews()
        val tools = listOf(Accessory.BLADE, Accessory.WHISK)
        accRow.addView(Ui.segments(c, tools.map { it.label }, tools.indexOf(accessory)) { setAccessory(tools[it]) })

        // Pour une étape de recette, le bol d'aujourd'hui ne compte pas.
        val bowl = if (onPick == null && a.snapshot.hasSample) a.snapshot.actualTempC else null
        val v = SafetyPolicy.checkJob(spec(), bowl).filter { it.code != SafetyPolicy.HOT_BLEND }
        hint.text = v.firstOrNull()?.message ?: if (onPick == null && a.snapshot.hot && speed >= 4) tr("Contenu chaud : confirmation demandée") else idleHint()
        Ui.setButtonEnabled(startBtn, v.isEmpty())
        showRing(a.snapshot)
    }

    /**
     * Anneau : température mesurée et repère de consigne. Le repère suit la carte Température dès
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
        tempCard.repeatEnabled = !live
        speedCard.repeatEnabled = !live
        val editing = pendingEdit || SystemClock.uptimeMillis() < ownTargetUntil
        if (following && !editing) {
            // Le réglage de la cuisson, d'où qu'il vienne (cet écran, un téléphone) ; la carte Durée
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
                if (onlyTime) timeCard.set(Ui.clock(seconds * 1000L), "", tr("restant")) else refresh()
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
     * Une cuisson manuelle se commande ici : temps, vitesse et température sont déjà sur les cartes, la barre du bas ne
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
        balanceBtn.visibility = if (done) View.GONE else View.VISIBLE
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
