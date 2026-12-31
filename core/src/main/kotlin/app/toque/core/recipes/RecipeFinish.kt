package app.toque.core.recipes

/**
 * Fin estimée d'une recette guidée (#175, spocky) : ce qui reste de temps connu, en secondes, plus une part pour
 * chaque geste (éplucher, peser, verser). Aucune étape ne dit combien dure un geste : la part vient de la durée
 * totale de la recette ([gestureShare]), et l'heure qu'on en tire reste dite « estimée ».
 */
object RecipeFinish {
    /**
     * De l'étape [from] à la dernière ([count] étapes) : la durée du réglage machine ([machineSeconds], 0 sans) ou,
     * pour une étape à la main, celle écrite dans son texte ([handSeconds], « laisser reposer 10 min »). Les étapes
     * de [done] ne comptent plus ; celles couvertes par la cuisson en cours ([running]) comptent pour ce qu'il lui
     * reste ([runningLeftS]).
     */
    fun remainingSeconds(
        from: Int,
        count: Int,
        machineSeconds: (Int) -> Int,
        handSeconds: (Int) -> Int,
        done: Set<Int>,
        running: IntRange? = null,
        runningLeftS: Long = 0,
    ): Long {
        var left = if (running != null) runningLeftS.coerceAtLeast(0) else 0L
        for (i in from.coerceAtLeast(0) until count) {
            if (i in done || (running != null && i in running)) continue
            val m = machineSeconds(i)
            left += (if (m > 0) m else handSeconds(i)).coerceAtLeast(0)
        }
        return left
    }

    /** Un geste, quand la recette n'a pas de durée totale. */
    const val GESTURE_S = 45
    private const val MIN_GESTURE_S = 20
    /** Au-delà, la durée totale compte une attente que les étapes ne disent pas (une nuit au frais), pas des gestes. */
    private const val MAX_GESTURE_S = 300

    /**
     * Part de chaque geste, en secondes : la durée totale annoncée moins le temps connu de toutes les étapes
     * ([knownSeconds]), partagée entre les [gestures] étapes qui n'ont pas de durée.
     */
    fun gestureShare(totalMinutes: Int, knownSeconds: Long, gestures: Int): Int {
        if (gestures <= 0) return 0
        if (totalMinutes <= 0) return GESTURE_S
        return ((totalMinutes * 60L - knownSeconds) / gestures).coerceIn(MIN_GESTURE_S.toLong(), MAX_GESTURE_S.toLong()).toInt()
    }

    /** Temps des gestes de [from] à la dernière étape ; [spentS] : déjà passé sur l'étape [from]. */
    fun gestureSeconds(from: Int, count: Int, gesture: (Int) -> Boolean, share: Int, spentS: Long, done: Set<Int>, running: IntRange? = null): Long {
        var left = 0L
        for (i in from.coerceAtLeast(0) until count) {
            if (!gesture(i) || i in done || (running != null && i in running)) continue
            left += if (i == from) (share - spentS).coerceAtLeast(0) else share.toLong()
        }
        return left
    }
}
