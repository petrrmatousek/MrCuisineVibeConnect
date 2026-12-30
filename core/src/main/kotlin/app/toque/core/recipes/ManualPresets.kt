package app.toque.core.recipes

import app.toque.core.json.Json
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str

/** Un réglage de cuisson manuelle gardé sous un nom (« Porridge » : 90 °C, vitesse 1, 12 min). */
data class ManualPreset(val name: String, val machine: StepMachine)

/**
 * Les réglages gardés par la personne, dans l'ordre où elle les a créés. Liste immuable, enregistrée en
 * JSON dans les réglages de Toque. Un réglage n'est qu'un point de départ de l'écran de cuisson manuelle :
 * rien ne démarre sans « Démarrer », et la sécurité le revérifie.
 */
object ManualPresets {
    const val MAX = 20
    const val MAX_NAME = 24

    fun cleanName(text: String): String {
        val s = text.trim().replace(Regex("\\s+"), " ")
        if (s.length <= MAX_NAME) return s
        val end = if (Character.isHighSurrogate(s[MAX_NAME - 1])) MAX_NAME - 1 else MAX_NAME
        return s.substring(0, end).trim()
    }

    /** Lit la liste enregistrée ; une entrée illisible, sans nom ou qui n'est pas une cuisson manuelle est ignorée. */
    fun decode(text: String): List<ManualPreset> {
        if (text.isBlank()) return emptyList()
        val items = try { Json.parse(text).list() } catch (_: Exception) { return emptyList() }
        return items.mapNotNull { item ->
            val m = item.obj()
            val name = cleanName(m.str("name").orEmpty())
            val machine = RecipeCodec.parseMachine(m["machine"].obj())
            if (name.isEmpty() || machine == null || machine.program != StepProgram.MANUAL || machine.seconds <= 0) null
            else ManualPreset(name, machine)
        }.distinctBy { it.name.lowercase() }.take(MAX)
    }

    fun encode(all: List<ManualPreset>): String =
        Json.write(all.map { linkedMapOf("name" to it.name, "machine" to RecipeCodec.machineMap(it.machine)) })

    fun find(all: List<ManualPreset>, name: String): ManualPreset? = all.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun without(all: List<ManualPreset>, name: String): List<ManualPreset> = all.filterNot { it.name.equals(name, ignoreCase = true) }

    /**
     * Garde [preset] ; [replaces] : le nom du réglage ouvert, qu'il remplace à sa place. Un autre réglage du même
     * nom est remplacé aussi. Null : la liste est pleine.
     */
    fun with(all: List<ManualPreset>, preset: ManualPreset, replaces: String? = null): List<ManualPreset>? {
        val at = all.indexOfFirst { it.name.equals(replaces ?: preset.name, ignoreCase = true) }
        if (at < 0) {
            val rest = without(all, preset.name)
            return if (rest.size >= MAX) null else rest + preset
        }
        return all.mapIndexedNotNull { i, p ->
            if (i == at) preset else p.takeUnless { it.name.equals(preset.name, ignoreCase = true) }
        }
    }
}

/**
 * Le plat finit chaud dans le bol : la dernière étape machine chauffe à [KEEP_WARM_FROM_C] °C au moins, en
 * cuisson manuelle ou lente. Pas la vapeur (le plat est dans les plateaux), ni un plat fini à froid.
 */
fun Recipe.endsHotInBowl(): Boolean {
    val last = steps.mapNotNull { it.machine }.lastOrNull { it.program != StepProgram.TURBO } ?: return false
    return (last.program == StepProgram.MANUAL || last.program == StepProgram.SLOW_COOK) && last.tempC >= KEEP_WARM_FROM_C
}

/** On propose « Garder au chaud » après une cuisson à cette température au moins. */
const val KEEP_WARM_FROM_C = 60
