package app.toque.ui.screens

import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import app.toque.ai.AiClient
import app.toque.ai.AiSettings
import app.toque.core.ai.AiDiets
import app.toque.core.i18n.tr
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Ui
import app.toque.ui.WaitLine

/**
 * Un écran qui envoie une demande à l'IA et attend sa réponse : ce qui manque avant, le temps qui
 * passe pendant, la faute après. Quitter l'écran annule la demande.
 */
internal abstract class AiTaskScreen(a: MainActivity) : Screen(a) {
    override val offersScale get() = false
    override val keepAwake get() = task != null
    /** La ligne d'état, avec l'arc qui tourne tant qu'une demande est en cours. */
    protected val waitLine: WaitLine by lazy { WaitLine(c) }
    protected val status: TextView get() = waitLine.text
    protected var task: AiClient.Task? = null
        private set(value) { field = value; waitLine.busy = value != null }
    protected var active = false
        private set
    private var startedAt = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (task == null) return
            status.text = waiting(seconds())
            status.postDelayed(this, 1000)
        }
    }

    protected fun access(): AiAccess? = AiAccess.of(a, AiSettings(c).textProvider)
    private fun seconds() = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
    protected fun clock(seconds: Int) = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)

    /** Ce que l'écran dit après [seconds] secondes d'attente. */
    protected abstract fun waiting(seconds: Int): String
    /** Boutons et champs selon [task] et [access]. */
    protected abstract fun render()

    protected fun idleText(): String = access()?.message.orEmpty()

    /** Les régimes du foyer s'appliquent : la personne le voit avant d'envoyer. */
    protected fun dietsText(): String = AiDiets.of(AiSettings(c).diets).let { chosen ->
        if (chosen.isEmpty()) "" else tr("Régime pris en compte : %s", chosen.joinToString(", ") { it.label })
    }

    /** Lance [request] ; [done] ne reçoit que sa réussite, l'écran étant toujours devant. */
    protected fun <T> ask(request: ((AiClient.Result<T>) -> Unit) -> AiClient.Task, failed: () -> Unit = {}, done: (T) -> Unit) {
        if (!active || task != null || access() != null) return
        a.hideKeyboard()
        startedAt = SystemClock.elapsedRealtime()
        task = request { result ->
            task = null
            status.removeCallbacks(tick)
            if (active && a.current === this) {
                val value = result.value
                status.text = if (value == null) result.error else idleText()
                render()
                if (value != null) done(value) else failed()
            }
        }
        status.text = waiting(0)
        status.postDelayed(tick, 1000)
        render()
    }

    protected open fun cancel() {
        task?.cancel()
        task = null
        status.removeCallbacks(tick)
        status.text = idleText()
        render()
    }

    protected fun field(hintText: String, max: Int, lines: Int) = EditText(c).apply {
        filters = arrayOf(InputFilter.LengthFilter(max))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.uf(21f))
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.TEXT3)
        hint = hintText
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 2
        maxLines = lines
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = Ui.round(Ui.SURFACE2, 16f, Ui.STROKE, 1f)
        setPadding(Ui.u(16), Ui.u(12), Ui.u(16), Ui.u(12))
    }

    override fun onShow() {
        active = true
        if (task == null) status.text = idleText()
        render()
    }

    override fun onHide() { active = false; cancel() }
    override fun onAppPause() { cancel() }
}
