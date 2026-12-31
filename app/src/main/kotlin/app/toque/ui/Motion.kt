package app.toque.ui

import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Les animations de passage d'un écran, d'une étape ou d'une fenêtre à l'autre. Seul ce qui arrive bouge, sur
 * une courte distance : ce qui part a déjà quitté l'écran, et ce qui arrive répond au doigt tout de suite.
 * La barre machine et son bouton Stop ne sont jamais animés.
 */
object Motion {
    /** D'où vient ce qui arrive : la droite en avançant, la gauche en revenant, nulle part pour un remplacement. */
    enum class From(val side: Int) { RIGHT(1), LEFT(-1), NOWHERE(0) }

    const val SCREEN_MS = 200L
    const val CARD_MS = 160L
    private const val SCREEN_SHIFT = 36f
    private const val CARD_SCALE = 0.96f
    private val slowDown = DecelerateInterpolator(1.6f)

    /** Fait glisser [v] à sa place en apparaissant ; une animation interrompue repart du début, jamais à moitié. */
    fun enter(v: View, from: From) {
        v.animate().cancel()
        v.alpha = 0f
        v.translationX = Ui.uf(SCREEN_SHIFT) * from.side
        v.animate().alpha(1f).translationX(0f).setDuration(SCREEN_MS).setInterpolator(slowDown).start()
    }

    /** Comme [enter], sans toucher à la transparence : c'est elle qui montre qu'un bouton est refusé. */
    fun slide(v: View, from: From) {
        v.translationX = Ui.uf(SCREEN_SHIFT) * from.side
        v.animate().translationX(0f).setDuration(SCREEN_MS).setInterpolator(slowDown).start()
    }

    /** Une fenêtre s'ouvre en grandissant à peine ; son voile a déjà son fondu. */
    fun open(card: View) {
        card.scaleX = CARD_SCALE
        card.scaleY = CARD_SCALE
        card.animate().scaleX(1f).scaleY(1f).setDuration(CARD_MS).setInterpolator(slowDown).start()
    }
}
