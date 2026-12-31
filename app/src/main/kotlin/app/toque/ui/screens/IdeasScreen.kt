package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import app.toque.ai.AiClient
import app.toque.core.ai.DishIdea
import app.toque.core.i18n.tr
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Ui

/** Ce qu'il y a à la maison, et des plats à en faire ; un plat touché devient une demande de recette, à compléter ou à envoyer. */
internal class IdeasScreen(a: MainActivity) : AiTaskScreen(a) {
    override val title = tr("Que cuisiner avec ce que j'ai ?")
    private lateinit var input: EditText
    private lateinit var submit: View
    private lateinit var cancelButton: View
    private lateinit var keyButton: View
    private lateinit var results: LinearLayout
    private lateinit var scroll: ScrollView
    private var home = ""

    override fun build(): View {
        val content = Ui.vertical(c)
        content.setPadding(Ui.u(24), Ui.u(10), Ui.u(24), Ui.u(18))
        val card = Ui.card(c)
        card.addView(Ui.text(c, tr("Écrivez ce que vous avez à la maison. L'IA propose quelques plats, vous en choisissez un."), 20f, Ui.TEXT))
        dietsText().let { if (it.isNotEmpty()) card.addView(Ui.text(c, it, 17f, Ui.TEXT2), Ui.lp(t = 6)) }
        input = field(tr("Ex. : poulet, carottes, riz, crème"), 1500, 4)
        card.addView(input, Ui.lp(t = 12))
        status = Ui.text(c, "", 18f, Ui.TEXT2)
        card.addView(status, Ui.lp(t = 12))
        val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
        submit = Ui.button(c, tr("Proposer des plats"), Ui.Style.PRIMARY, Icon.Kind.BOLT) { send() }
        row.addView(submit, Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
        cancelButton = Ui.button(c, tr("Annuler"), Ui.Style.SECONDARY) { cancel() }
        row.addView(cancelButton)
        keyButton = Ui.button(c, tr("Assistant IA"), Ui.Style.SECONDARY) { access()?.open() }
        row.addView(keyButton)
        card.addView(row, Ui.lp(t = 14))
        content.addView(card)
        results = Ui.vertical(c)
        content.addView(results)
        scroll = Ui.scroll(c, content)
        return scroll
    }

    override fun onKeyboard(visible: Boolean) { if (visible && input.hasFocus()) Ui.revealInScroll(scroll, input, submit) }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.length < 3) { status.text = tr("Écrivez au moins un ingrédient."); return }
        home = text
        ask<List<DishIdea>>({ AiClient.ideas(c, text, it) }) { show(it) }
    }

    internal fun show(ideas: List<DishIdea>) {
        results.removeAllViews()
        if (ideas.isEmpty()) status.text = tr("Aucune idée avec cela. Ajoutez un ingrédient et réessayez.")
        for (idea in ideas) {
            val card = Ui.vertical(c)
            card.setPadding(Ui.u(22), Ui.u(16), Ui.u(22), Ui.u(16))
            card.background = Ui.pressable(Ui.round(Ui.SURFACE, 24f, Ui.STROKE, 1f), 24f)
            val head = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
            head.addView(Ui.text(c, idea.title, 22f, Ui.TEXT, Ui.MEDIUM), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            head.addView(Ui.chip(c, "${idea.minutes} min", Icon.Kind.CLOCK), Ui.lp(Ui.WRAP, Ui.WRAP, l = 12))
            card.addView(head)
            card.addView(Ui.text(c, idea.description, 18f, Ui.TEXT2).apply { setLineSpacing(0f, 1.12f) }, Ui.lp(t = 4))
            card.addView(if (idea.missing.isEmpty()) Ui.text(c, tr("Vous avez tout."), 17f, Ui.OK, Ui.MEDIUM)
                else Ui.text(c, tr("Il manque : %s", idea.missing.joinToString(", ")), 17f, Ui.WARN), Ui.lp(t = 6))
            card.isClickable = true
            card.setOnClickListener { if (task == null) a.push(AiRequestScreen(a, prompt(idea))) }
            results.addView(card, Ui.lp(t = 12))
        }
        // Les plats commencent sous le champ : les amener à l'écran.
        if (ideas.isNotEmpty()) scroll.post { scroll.smoothScrollTo(0, results.top - Ui.u(8)) }
    }

    /** La demande de recette, telle qu'on l'aurait écrite : la personne peut encore y ajouter le nombre de personnes. */
    private fun prompt(idea: DishIdea) = "${idea.title}. ${idea.description}\n" + tr("À la maison : %s", home)

    override fun waiting(seconds: Int): String = tr("L'IA cherche des idées… %s", clock(seconds))

    override fun render() {
        input.isEnabled = task == null
        val missing = access()
        submit.visibility = if (missing == null) View.VISIBLE else View.GONE
        Ui.setButtonEnabled(submit, active && task == null)
        cancelButton.visibility = if (task != null) View.VISIBLE else View.GONE
        keyButton.visibility = if (missing != null) View.VISIBLE else View.GONE
    }
}
