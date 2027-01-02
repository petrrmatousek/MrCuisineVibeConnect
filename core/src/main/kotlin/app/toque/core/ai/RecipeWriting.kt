package app.toque.core.ai

import app.toque.core.machine.Accessory
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram

/**
 * Une recette en train de s'écrire, pour la montrer à mesure : ce qui est déjà lisible d'une réponse inachevée. Rien
 * d'ici ne va plus loin que l'écran d'attente : la recette proposée est relue d'un bloc par [AiProtocol.parseRecipe].
 */
data class RecipeWriting(val title: String = "", val servings: Int = 0, val minutes: Int = 0,
                         val ingredients: List<String> = emptyList(), val steps: List<Step> = emptyList()) {
    /** [detail] : le réglage ou la pesée, une fois entier. */
    data class Step(val text: String, val setting: String = "", val weigh: String = "")

    companion object {
        private const val MAX = 60

        /** [raw] : le début d'une réponse. Ce qui ne se lit pas (encore) manque, sans erreur. */
        fun of(raw: String): RecipeWriting {
            val at = raw.indexOf('{')
            if (at < 0) return RecipeWriting()
            val m = Partial(raw, at).value() as? Node ?: return RecipeWriting()
            return RecipeWriting(
                title = m.text("title").take(120),
                servings = m.number("servings"), minutes = m.number("totalMinutes"),
                // Le nom vient avant la quantité, qui se lit devant lui : la ligne attend d'être entière.
                ingredients = m.nodes("ingredients").filter { it.closed }.map { Ingredient(it.text("qty"), it.text("unit"), it.text("name")).display }
                    .filter { it.isNotBlank() },
                steps = m.nodes("steps").map { Step(it.text("text"), setting(it.fields["machine"]), weigh(it.fields["weigh"])) }
                    .filter { it.text.isNotEmpty() })
        }

        private fun setting(v: Any?): String {
            val m = v as? Node ?: return ""
            if (!m.closed) return ""
            val program = AiPrograms.of(m.text("program")) ?: StepProgram.MANUAL
            if (program != StepProgram.MANUAL)
                return AiPrograms.machine(program, m.number("seconds"), m.number("tempC").coerceIn(0, 130), m.number("pulses")).summary
            if (m.number("seconds") <= 0) return ""
            return StepMachine(seconds = m.number("seconds"), speed = m.number("speed").coerceIn(0, 10), tempC = m.number("tempC").coerceIn(0, 130),
                reverse = m.fields["reverse"] == true, accessory = if (m.text("accessory") == "whisk") Accessory.WHISK else Accessory.BLADE).summary
        }

        private fun weigh(v: Any?): String {
            val m = v as? Node ?: return ""
            return if (m.closed && m.number("grams") > 0) "${m.number("grams")} g · ${m.text("label")}" else ""
        }
    }

    private class Node(val fields: Map<String, Any?>, val closed: Boolean) {
        fun text(key: String): String = (fields[key] as? String).orEmpty().trim()
        fun number(key: String): Int = (fields[key] as? Long)?.takeIf { it in 0..100_000 }?.toInt() ?: 0
        fun nodes(key: String): List<Node> = (fields[key] as? List<*>).orEmpty().filterIsInstance<Node>().take(MAX)
    }

    /** Lecteur de JSON qui s'arrête sans se plaindre là où le texte s'arrête. Un nombre ou un mot coupé n'est pas rendu. */
    private class Partial(private val s: String, private var i: Int) {
        private var depth = 0
        private val end get() = i >= s.length
        private fun ws() { while (!end && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            ws()
            if (end || depth > 16) { i = s.length; return null }
            return when (s[i]) {
                '{' -> { depth++; obj().also { depth-- } }
                '[' -> { depth++; list().also { depth-- } }
                '"' -> string()
                else -> {
                    val from = i
                    while (!end && s[i] !in ",]} \n\r\t") i++
                    if (i == from) { i = s.length; return null }
                    if (end) null else when (val w = s.substring(from, i)) { "true" -> true; "false" -> false; else -> w.toLongOrNull() }
                }
            }
        }

        private fun obj(): Node {
            i++
            val m = LinkedHashMap<String, Any?>()
            while (true) {
                ws()
                if (end) return Node(m, false)
                when (s[i]) {
                    '}' -> { i++; return Node(m, true) }
                    ',' -> i++
                    '"' -> {
                        val key = string()
                        ws()
                        if (end || s[i] != ':') { i = s.length; return Node(m, false) }
                        i++
                        m[key] = value()
                    }
                    else -> { i = s.length; return Node(m, false) }
                }
            }
        }

        private fun list(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            while (true) {
                ws()
                if (end) return l
                when (s[i]) {
                    ']' -> { i++; return l }
                    ',' -> i++
                    else -> l += value()
                }
            }
        }

        private fun string(): String {
            i++
            val b = StringBuilder()
            while (!end) {
                val ch = s[i++]
                if (ch == '"') return b.toString()
                if (ch != '\\') { b.append(if (ch.isISOControl()) ' ' else ch); continue }
                if (end) break
                when (val e = s[i++]) {
                    'n', 'r', 't' -> b.append(if (e == 'n') '\n' else ' ')
                    'b', 'f' -> {}
                    'u' -> {
                        if (i + 4 > s.length) { i = s.length; break }
                        s.substring(i, i + 4).toIntOrNull(16)?.let { b.append(it.toChar()) }
                        i += 4
                    }
                    else -> b.append(e)
                }
            }
            // Une moitié de caractère (émoji) attend l'autre.
            if (b.isNotEmpty() && b.last().isHighSurrogate()) b.setLength(b.length - 1)
            return b.toString()
        }
    }
}
