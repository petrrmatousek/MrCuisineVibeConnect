package app.toque.core.ai

import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepSettings
import app.toque.core.robot.RobotProfile

/**
 * Les programmes du robot qu'une recette IA peut demander, sous un nom anglais que les modèles comprennent
 * (les clés de [StepProgram] sont en français). Le modèle choisit le programme, sa durée et, s'il en a une,
 * sa température ; tout le reste vient de [StepSettings.default], jamais du modèle.
 */
object AiPrograms {
    private val NAMES = linkedMapOf(
        StepProgram.MANUAL to "manual", StepProgram.KNEAD to "knead", StepProgram.STEAM to "steam",
        StepProgram.TOAST to "sear", StepProgram.TURBO to "turbo", StepProgram.MIXER to "blend",
        StepProgram.SMOOTHIE to "smoothie", StepProgram.SOUS_VIDE to "sous_vide", StepProgram.SLOW_COOK to "slow_cook",
        StepProgram.FERMENT to "ferment", StepProgram.SLICER to "slicer",
    )
    /** Le programme le plus long (sous-vide, 12 h) : au-delà, le nombre lui-même n'a pas de sens. */
    const val MAX_SECONDS = 12 * 3600

    val names: List<String> = NAMES.values.toList()

    fun name(p: StepProgram): String = NAMES.getValue(p)
    fun of(name: String?): StepProgram? = NAMES.entries.firstOrNull { it.value == name }?.key

    /**
     * Le réglage du programme [p] (pas la cuisson manuelle). La durée est ramenée dans les bornes du programme :
     * un modèle écrit volontiers « pétrir 5 min », et le moteur n'en fait que 2. Une température hors de la plage
     * n'est pas corrigée : elle changerait la cuisson, [AiRecipes.problem] la refuse.
     */
    fun machine(p: StepProgram, seconds: Int, tempC: Int, pulses: Int): StepMachine {
        val k = StepSettings.kind(p)
        return if (p == StepProgram.TURBO) k.default.copy(pulses = if (pulses > 0) pulses.coerceIn(k.minPulses, k.maxPulses) else k.default.pulses)
        else k.default.copy(seconds = if (seconds > 0) seconds.coerceIn(k.minSeconds, k.maxSeconds) else k.default.seconds,
            tempC = if (p.heated && tempC > 0) tempC else k.default.tempC)
    }

    /** Les programmes de [robot], une ligne chacun, avec les bornes que le robot applique. */
    fun instructions(robot: RobotProfile): String = StepSettings.kinds(robot).filter { it.program != StepProgram.MANUAL }.joinToString("\n") { k ->
        val time = "seconds ${k.minSeconds}–${k.maxSeconds}"
        val heat = "$time, tempC ${k.minTempC}–${k.maxTempC}"
        "- ${name(k.program)}: " + when (k.program) {
            StepProgram.KNEAD -> "every dough that needs kneading (yeast, bread, pizza, pasta); alternates direction with pauses. " +
                "$time, normally ${k.maxSeconds}. Never knead with manual. Once per dough: the motor has to cool down for 30 min afterwards."
            StepProgram.STEAM -> "steaming in the steamer or the simmering basket, the blade stands still. $time. " +
                "At least 500 g water goes into the bowl first, as its own weigh step."
            StepProgram.TOAST -> "browning onions, bacon or meat at 130 C with gentle stirring. $time."
            StepProgram.TURBO -> "short bursts at full speed while the cook holds the button (ice, nuts, hard cheese), never with hot contents. " +
                "pulses ${k.minPulses}–${k.maxPulses}, seconds 0."
            StepProgram.MIXER -> "fine puree of soups and sauces at speed 8. $time."
            StepProgram.SMOOTHIE -> "smoothies and frozen fruit at speed 10. $time."
            StepProgram.SOUS_VIDE -> "food sealed in bags in a water bath. $heat."
            StepProgram.SLOW_COOK -> "long gentle braising, stirred only at the start. $heat."
            StepProgram.FERMENT -> "yoghurt, or dough rising in the bowl. $heat."
            StepProgram.SLICER -> "slicing and grating with the separate food processor attachment, only when the request says the cook has it. $time."
            StepProgram.MANUAL -> ""
        }
    }
}
