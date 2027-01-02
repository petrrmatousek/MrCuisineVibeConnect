package app.toque.core.ai

import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.QuantityLinks
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeAdjustments
import app.toque.core.recipes.Step
import app.toque.core.recipes.Weigh
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Les pesées qu'un modèle a oubliées. Les consignes demandent une pesée par ingrédient, mais un petit modèle écrit
 * parfois « Ajoutez le sucre et la levure. » en ne pesant que la levure : le sucre, pourtant en grammes dans la
 * liste, n'avait alors pas de balance. [complete] ajoute ces étapes ; il n'en retire ni n'en corrige aucune.
 *
 * Seul ce qui va sûrement dans le bol est complété (nommé avec une autre pesée, dans une étape du robot, ou ajouté
 * juste avant l'une d'elles) : du beurre pour la poêle ou du sucre à saupoudrer n'a rien à faire sur la balance.
 * Dans le doute (deux ingrédients du même nom, « la moitié du sucre »), rien ne change.
 */
object AiWeighing {
    private const val MAX_STEPS = 60
    private val UNITS = setOf("g", "kg", "ml", "cl", "l")
    /** Petits mots des langues de Toque, et mots de liaison : ils ne nomment pas un ingrédient. */
    private val LINKS = setOf("and", "und", "the", "les", "des", "del", "las", "los", "mit", "der", "die", "das", "den", "con", "com",
        "avec", "pour", "with", "pro", "nebo", "oder")
    /** « La moitié », « le reste » : la quantité de la liste n'est pas celle de l'étape. */
    private val PARTS = listOf("half", "part", "rest", "remain", "pinch", "halft", "halb", "teil", "prise", "moitie", "pince", "mitad",
        "pizca", "meta", "pizzico", "metade", "polov", "pulk", "cast", "zbyt", "zbyv", "zbyl", "troch", "spetk", "polow", "czesc", "reszt", "szczypt")

    fun complete(r: Recipe): Recipe {
        val all = r.allIngredients
        val names = all.map { tokens(it.name) }
        // Les mots propres à chaque ingrédient : « vlažné » ne dit pas s'il s'agit du lait ou de l'eau.
        val own = names.mapIndexed { i, t -> t.filter { w -> names.withIndex().none { (j, o) -> j != i && o.any { same(it, w) } } } }
        fun named(k: Int, text: List<String>) = own[k].any { w -> text.any { same(it, w) } }

        val steps = r.steps.flatMap { split(it, all, own) }.toMutableList()
        val missing = all.indices.filter { k ->
            own[k].isNotEmpty() && grams(all[k]) != null && steps.none { s -> s.weigh?.let { weighs(it, all[k], names[k], own[k]) } == true }
        }
        val new = ArrayList<Step>()
        // Après l'étape [at] et les pesées déjà ajoutées à sa suite : elles restent dans l'ordre de la liste.
        fun after(at: Int, s: Step) { var i = at + 1; while (i < steps.size && new.any { it === steps[i] }) i++; steps.add(i, s); new += s }
        for (k in missing) {
            if (steps.size >= MAX_STEPS) break
            val at = steps.indexOfFirst { named(k, tokens(it.text)) }
            if (at < 0) continue
            val s = steps[at]
            val text = tokens(s.text)
            val g = grams(all[k])!!
            if (text.any { w -> PARTS.any { w.startsWith(it) } }) continue
            // Un poids déjà écrit dans l'étape doit être le sien, ou celui de ce qu'elle pèse.
            if (Regex("\\d+").findAll(s.text).any { n -> n.value.toIntOrNull().let { it != g && it != s.weigh?.grams } }) continue
            val added = Step(title(all[k]), weigh = Weigh(all[k].name.take(160), g), group = s.group)
            // « Ajoutez le sucre et la levure. » : rien d'autre à dire que ce qu'on ajoute.
            val extra = text.count { w -> w !in LINKS && all.indices.none { i -> names[i].any { same(it, w) } } }
            when {
                s.machine != null -> steps.add(at, added)
                s.weigh != null && extra <= 1 -> {
                    // Le texte nommerait encore l'ingrédient pesé à part : chaque étape ne nomme que le sien.
                    val label = s.weigh.label
                    steps[at] = s.copy(text = label.replaceFirstChar { it.uppercase() })
                    steps.add(at, added)
                }
                s.weigh != null -> after(at, added)
                extra > 1 || !intoTheBowl(steps, at) -> {}
                all.indices.count { named(it, text) } == 1 -> steps[at] = s.copy(weigh = added.weigh)
                else -> after(at, added)
            }
        }
        return if (steps == r.steps) r else r.copy(steps = steps)
    }

    /** Une pesée de deux ingrédients à la fois (« sucre et sel, 20 g ») : une pesée pour chacun, si le total est le leur. */
    private fun split(s: Step, all: List<Ingredient>, own: List<List<String>>): List<Step> {
        val w = s.weigh ?: return listOf(s)
        val label = tokens(w.label)
        val both = all.indices.filter { k -> own[k].any { o -> label.any { same(it, o) } } }
        val parts = both.map { grams(all[it]) ?: return listOf(s) }
        if (both.size < 2 || abs(parts.sum() - w.grams) > 1) return listOf(s)
        return both.mapIndexed { i, k -> Step(title(all[k]), weigh = Weigh(all[k].name.take(160), parts[i]), group = s.group) }
    }

    /** L'étape suivante du même titre pèse ou travaille dans le bol : ce qu'on ajoute ici y va aussi. */
    private fun intoTheBowl(steps: List<Step>, at: Int): Boolean =
        steps.getOrNull(at + 1)?.let { (it.machine != null || it.weigh != null) && it.group == steps[at].group } == true

    private fun weighs(w: Weigh, i: Ingredient, name: List<String>, own: List<String>): Boolean {
        val label = tokens(w.label)
        return own.any { o -> label.any { same(it, o) } } || w.grams == grams(i) && name.any { o -> label.any { same(it, o) } }
    }

    private fun title(i: Ingredient): String = i.name.trim().replaceFirstChar { it.uppercase() }

    /** Le poids entier de l'ingrédient, s'il est donné en poids ou en volume ; null pour des pièces ou des cuillères. */
    private fun grams(i: Ingredient): Int? =
        if (i.unit.trim().lowercase() !in UNITS) null
        else QuantityLinks.grams(i)?.roundToInt()?.takeIf { it in 1..RecipeAdjustments.MAX_GRAMS }

    private fun tokens(text: String): List<String> = QuantityLinks.norm(text).split(' ').filter { it.length > 2 && it !in LINKS && !it.all(Char::isDigit) }

    /** Le même mot à une terminaison près (« mouka », « mouku ») : les langues à déclinaisons changent la fin. */
    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        val short = min(a.length, b.length)
        if (abs(a.length - b.length) > 3) return false
        return a.commonPrefixWith(b).length >= maxOf(3, short - if (short > 5) 2 else 1)
    }
}
