package app.toque.ui.screens

import android.view.View
import app.toque.ai.AiClient
import app.toque.ai.AiSettings
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.recipes.Recipe
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Ui

/** Traduire [recipe] : une copie dans Mes recettes, ouverte dans l'éditeur. L'original et tous les réglages restent tels quels. */
internal class TranslateScreen(a: MainActivity, private val recipe: Recipe) : AiTaskScreen(a) {
    override val title = tr("Traduire la recette")
    private lateinit var submit: View
    private lateinit var cancelButton: View

    override fun build(): View {
        val content = Ui.vertical(c)
        content.setPadding(Ui.u(24), Ui.u(10), Ui.u(24), Ui.u(18))
        val card = Ui.card(c)
        card.addView(Ui.text(c, recipe.title, 26f, Ui.TEXT, Ui.MEDIUM))
        val language = java.util.Locale.forLanguageTag(AiClient.recipeLanguage(c)).getDisplayLanguage(I18n.locale)
        card.addView(Ui.text(c, tr("Langue de la traduction : %s", language), 20f, Ui.TEXT), Ui.lp(t = 12))
        card.addView(Ui.text(c, tr("Les textes de la recette sont envoyés à %s. Les réglages du robot, les pesées et les quantités ne changent pas. Vous relisez la traduction avant de l'enregistrer dans Mes recettes.",
            AiSettings(c).textProvider.label), 18f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = 8))
        status = Ui.text(c, "", 18f, Ui.TEXT2)
        card.addView(status, Ui.lp(t = 16))
        val row = Ui.horizontal(c)
        submit = Ui.button(c, tr("Traduire"), Ui.Style.PRIMARY, Icon.Kind.GLOBE) { send() }
        row.addView(submit, Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
        cancelButton = Ui.button(c, tr("Annuler"), Ui.Style.SECONDARY) { if (task != null) cancel() else a.back() }
        row.addView(cancelButton)
        card.addView(row, Ui.lp(t = 16))
        content.addView(card)
        return Ui.scroll(c, content)
    }

    private fun send() = ask<Recipe>({ AiClient.translate(c, recipe, it) }) { a.replace(RecipeEditScreen(a, it, isNew = true)) }

    override fun waiting(seconds: Int): String = tr("Traduction en cours… %s", clock(seconds))
    override fun render() = Ui.setButtonEnabled(submit, active && task == null && access() == null)
}
