package app.toque.core

import app.toque.core.recipes.RecipeFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeFinishTest {
    // Étapes : 0 à la main (« reposer 10 min »), 1 machine 5 min, 2 à la main sans durée, 3 machine 20 min.
    private val machine = intArrayOf(0, 300, 0, 1200)
    private val hand = intArrayOf(600, 0, 0, 0)

    private fun left(from: Int, done: Set<Int> = emptySet(), running: IntRange? = null, runningLeftS: Long = 0) =
        RecipeFinish.remainingSeconds(from, 4, { machine[it] }, { hand[it] }, done, running, runningLeftS)

    @Test fun addsMachineAndWrittenDurations() {
        assertEquals(600L + 300 + 1200, left(0))
        assertEquals(300L + 1200, left(1))
    }

    @Test fun runningStepCountsForWhatIsLeft() {
        assertEquals(90L + 1200, left(1, running = 1..1, runningLeftS = 90))
        // Deux étapes enchaînées en un programme : seulement son reste.
        assertEquals(400L, left(1, running = 1..3, runningLeftS = 400))
    }

    @Test fun doneStepsAndNothingKnown() {
        assertEquals(1200L, left(1, done = setOf(1)))
        assertEquals(0L, left(4))
        assertEquals(0L, RecipeFinish.remainingSeconds(0, 2, { 0 }, { 0 }, emptySet()))
    }

    @Test fun gesturesShareWhatTheTotalTimeLeaves() {
        // 33 min annoncées, 24 min 38 connues, 12 gestes.
        assertEquals(41, RecipeFinish.gestureShare(33, 1478, 12))
        assertEquals(RecipeFinish.GESTURE_S, RecipeFinish.gestureShare(0, 1478, 12))
        // Total plus court que les durées écrites, ou une nuit au frais : des gestes restent des gestes.
        assertEquals(20, RecipeFinish.gestureShare(10, 1478, 12))
        assertEquals(300, RecipeFinish.gestureShare(720, 600, 3))
        assertEquals(0, RecipeFinish.gestureShare(33, 1478, 0))
    }

    @Test fun gesturesLeftFromTheStepShown() {
        val gesture = { i: Int -> i != 2 }
        assertEquals(180L, RecipeFinish.gestureSeconds(0, 4, gesture, 60, 0, emptySet()))
        // Le geste en cours s'écoule, sans jamais devenir négatif.
        assertEquals(140L, RecipeFinish.gestureSeconds(0, 4, gesture, 60, 40, emptySet()))
        assertEquals(120L, RecipeFinish.gestureSeconds(0, 4, gesture, 60, 500, emptySet()))
        assertEquals(60L, RecipeFinish.gestureSeconds(1, 4, gesture, 60, 0, setOf(1)))
        assertEquals(60L, RecipeFinish.gestureSeconds(0, 4, gesture, 60, 0, emptySet(), running = 0..1))
    }

    /** Rizoto du 30/12, chronométré par le journal du robot : 33 min 01 du premier départ au dernier arrêt. */
    @Test fun aRealRecipeEndsAboutWhenItWasSaidTo() {
        val machine = intArrayOf(0, 0, 8, 0, 0, 0, 0, 300, 0, 0, 0, 0, 1080, 0, 0, 15, 15, 0)
        val hand = IntArray(18).also { it[17] = 60 }
        val gesture = { i: Int -> machine[i] == 0 && hand[i] == 0 }
        val known = RecipeFinish.remainingSeconds(0, 18, { machine[it] }, { hand[it] }, emptySet())
        val share = RecipeFinish.gestureShare(33, known, (0 until 18).count(gesture))
        // Depuis l'étape 3 (premier départ), sans la minute de repos de la fin.
        val left = RecipeFinish.remainingSeconds(2, 17, { machine[it] }, { hand[it] }, emptySet())
        val said = left + RecipeFinish.gestureSeconds(2, 17, gesture, share, 0, emptySet())
        assertTrue("durées seules : ${1981 - left} s d'écart", 1981 - left > 9 * 60)
        assertTrue("écart de ${1981 - said} s", kotlin.math.abs(1981 - said) < 3 * 60)
    }
}
