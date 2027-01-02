package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.toque.ai.AiClient
import app.toque.ai.RecipeReceiver
import app.toque.core.ai.WebRecipe
import app.toque.core.i18n.tr
import app.toque.core.qr.QrCode
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.RecipeWritingView
import app.toque.ui.QrView
import app.toque.ui.Ui

/**
 * Une recette du web : son lien (ou son texte) collé sur le téléphone, à gauche, ou tapé ici, à droite. L'IA la réécrit
 * pour le robot ; le résultat est une proposition comme les autres ([AiProposalScreen]).
 */
internal class WebRecipeScreen(a: MainActivity) : AiTaskScreen(a) {
    override val title = tr("Recette du web")
    private lateinit var qr: QrView
    private lateinit var qrMessage: TextView
    private lateinit var newCode: View
    private lateinit var input: EditText
    private lateinit var submit: View
    private lateinit var cancelButton: View
    private lateinit var keyButton: View
    private lateinit var scroll: ScrollView
    private lateinit var frame: FrameLayout
    private lateinit var form: View
    /** La recette qui s'écrit, à la place du code et du champ tant que l'IA y travaille. */
    private var writing: RecipeWritingView? = null
    private var receiver: RecipeReceiver? = null
    private val watch = object : Runnable {
        override fun run() {
            if (!active) return
            if (receiver != null && qr.code != null && receiver?.open == false) closeCode(tr("Code expiré"))
            view.postDelayed(this, 2000)
        }
    }

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(6), Ui.u(24), Ui.u(18))

        val left = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        left.setPadding(Ui.u(20), Ui.u(16), Ui.u(20), Ui.u(14))
        left.background = Ui.round(Ui.SURFACE, 24f)
        left.addView(Ui.text(c, tr("Depuis le téléphone"), 21f, Ui.TEXT, Ui.MEDIUM), Ui.lp(Ui.MATCH, Ui.WRAP))
        val box = FrameLayout(c)
        qr = QrView(c)
        box.addView(qr, Ui.flp())
        qrMessage = Ui.text(c, "", 18f, Ui.TEXT2).apply { gravity = Gravity.CENTER; setPadding(Ui.u(12), 0, Ui.u(12), 0) }
        box.addView(qrMessage, Ui.flp(Ui.MATCH, Ui.WRAP, Gravity.CENTER))
        left.addView(box, LinearLayout.LayoutParams(Ui.u(QR_SIZE), Ui.u(QR_SIZE)).apply { topMargin = Ui.u(12) })
        left.addView(Ui.text(c, tr("1. Téléphone sur le même Wi-Fi.\n2. Scannez le code avec l'appareil photo.\n3. Collez le lien et envoyez-le."),
            16f, Ui.TEXT).apply { setLineSpacing(0f, 1.2f) }, Ui.lp(Ui.MATCH, Ui.WRAP, t = 12))
        newCode = Ui.button(c, tr("Nouveau code"), Ui.Style.GHOST, height = 46, textSize = 16f) { openCode() }
        left.addView(newCode, Ui.lp(Ui.WRAP, Ui.WRAP, t = 8))
        root.addView(left, LinearLayout.LayoutParams(Ui.u(350), Ui.MATCH).apply { rightMargin = Ui.u(20) })

        val card = Ui.card(c)
        card.addView(Ui.text(c, tr("Ou collez ici le lien d'une page, ou le texte entier d'une recette."), 20f, Ui.TEXT))
        card.addView(Ui.text(c, tr("L'IA la réécrit pour le robot : étapes, réglages, pesées et langue. Vous la vérifiez avant de l'enregistrer."), 17f, Ui.TEXT2)
            .apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = 8))
        dietsText().let { if (it.isNotEmpty()) card.addView(Ui.text(c, it, 17f, Ui.TEXT2), Ui.lp(t = 6)) }
        input = field(tr("Lien ou texte de la recette"), WebRecipe.MAX_TEXT, 4)
        card.addView(input, Ui.lp(t = 12))
        card.addView(waitLine, Ui.lp(t = 12))
        val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        submit = Ui.button(c, tr("Convertir la recette"), Ui.Style.PRIMARY, Icon.Kind.BOLT) { send() }
        row.addView(submit, Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
        cancelButton = Ui.button(c, tr("Annuler"), Ui.Style.SECONDARY) { cancel() }
        row.addView(cancelButton)
        keyButton = Ui.button(c, tr("Assistant IA"), Ui.Style.SECONDARY) { access()?.open() }
        row.addView(keyButton)
        card.addView(row, Ui.lp(t = 14))
        scroll = Ui.scroll(c, card)
        root.addView(scroll, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        frame = FrameLayout(c)
        form = root
        frame.addView(root, Ui.flp())
        return frame
    }

    override fun onShow() {
        super.onShow()
        openCode()
        view.removeCallbacks(watch)
        view.postDelayed(watch, 2000)
    }

    override fun onHide() {
        super.onHide()
        closeCode("")
    }

    override fun onAppPause() {
        super.onAppPause()
        closeCode(tr("Code expiré"))
    }

    override fun onKeyboard(visible: Boolean) { if (visible && input.hasFocus()) Ui.revealInScroll(scroll, input, submit) }

    private fun openCode() {
        closeCode(tr("Préparation du code…"))
        val r = RecipeReceiver { text -> received(text) }
        receiver = r
        r.start { url -> if (receiver === r && active) showCode(url) }
    }

    /** Affiche le code de l'adresse [url] (null : pas de Wi-Fi). */
    internal fun showCode(url: String?) {
        qr.code = if (url == null) null else try { QrCode.encode(url, QrCode.ErrorCorrection.L) } catch (_: Throwable) { null }
        qrMessage.text = if (qr.code != null) "" else tr("Pas de Wi-Fi") + "\n" + tr("Connectez le robot au Wi-Fi de la maison dans les Paramètres Android.")
    }

    private fun closeCode(message: String) {
        receiver?.stop()
        receiver = null
        qr.code = null
        qrMessage.text = message
    }

    /** Le téléphone a envoyé un lien ou un texte : c'est déjà une demande, la conversion part aussitôt. */
    internal fun received(text: String) {
        val r = receiver
        receiver = null
        qr.code = null
        qrMessage.text = tr("Recette reçue du téléphone.")
        // La réponse au téléphone part encore : le port ne se ferme qu'un instant après.
        view.postDelayed({ r?.stop() }, 2000)
        if (task != null) return
        input.setText(text)
        send()
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (WebRecipe.address(text) == null && text.length < SHORTEST_TEXT) {
            status.text = tr("Collez le lien d'une page, ou le texte entier d'une recette.")
            return
        }
        ask<app.toque.core.recipes.Recipe>({ done ->
            closeWriting()
            writing = RecipeWritingView(c) { cancel() }.also { frame.addView(it, Ui.flp()) }
            form.visibility = View.INVISIBLE
            AiClient.webRecipe(c, text, { writing?.show(it) }, done)
        }, failed = { closeWriting() }) { recipe ->
            writing?.finish { if (active && a.current === this) a.replace(AiProposalScreen(a, recipe)) else closeWriting() }
        }
    }

    override fun cancel() {
        // La recette est là, ses derniers mots se posent : elle n'est pas perdue pour autant.
        if (writing?.closing == true) return
        closeWriting()
        super.cancel()
    }

    private fun closeWriting() {
        writing?.let { frame.removeView(it) }
        writing = null
        form.visibility = View.VISIBLE
    }

    override fun waiting(seconds: Int): String = AiRequestScreen.waiting(seconds, 0)

    override fun render() {
        input.isEnabled = task == null
        val missing = access()
        submit.visibility = if (missing == null) View.VISIBLE else View.GONE
        Ui.setButtonEnabled(submit, active && task == null)
        cancelButton.visibility = if (task != null) View.VISIBLE else View.GONE
        keyButton.visibility = if (missing != null) View.VISIBLE else View.GONE
    }

    private companion object {
        const val QR_SIZE = 230
        /** Un nom de plat n'est pas une recette : pour cela, il y a « Créer une recette IA ». */
        const val SHORTEST_TEXT = 80
    }
}
