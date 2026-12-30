package app.toque

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.IngredientGroup
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeSource
import app.toque.core.recipes.Step
import app.toque.core.recipes.Weigh
import app.toque.core.machine.JobState
import app.toque.core.recipes.ManualPresets
import app.toque.core.recipes.StepMachine
import app.toque.core.robot.RobotProfiles
import app.toque.core.update.Release
import app.toque.machine.MachineService
import app.toque.ui.MainActivity
import app.toque.ui.Ui
import app.toque.ui.screens.CookScreen
import app.toque.ui.screens.ManualScreen
import app.toque.ui.screens.ProgramsScreen
import app.toque.ui.screens.RecipeDoneScreen
import app.toque.ui.screens.SettingsScreen
import app.toque.update.CustomBuild
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Réglages gardés de la cuisson manuelle, « Garder au chaud », et version modifiée sans offre de mise à jour. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-rFR-w1024dp-h600dp-land-mdpi", application = ScreenshotApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresetsAndKeepWarmTest {
    private val outDir = File(System.getProperty("toque.screenshots") ?: "build/screenshots").apply { mkdirs() }
    private val app get() = RuntimeEnvironment.getApplication() as ScreenshotApp
    private lateinit var activity: MainActivity
    private var activityController: ActivityController<MainActivity>? = null
    private var serviceController: ServiceController<MachineService>? = null
    private val screenH = 600

    @After fun tearDown() {
        try {
            activityController?.pause()?.stop()?.destroy()
        } catch (_: Throwable) {
        }
        try {
            serviceController?.destroy()
        } catch (_: Throwable) {
        }
        CustomBuild.forTests = null
        RobotProfiles.active = RobotProfiles.MC_CONNECT
        idle(2)
    }

    private val decor get() = activity.window.decorView

    private fun idle(rounds: Int = 1) {
        repeat(rounds) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun start() {
        app.prefs.robotId = RobotProfiles.MC_SMART.id
        RobotProfiles.active = RobotProfiles.MC_SMART
        val service = Robolectric.buildService(MachineService::class.java).create().also { serviceController = it }.get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, MachineService::class.java),
            service.onBind(Intent(app, MachineService::class.java)))
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().also { activityController = it }.get()
        val end = System.currentTimeMillis() + 10_000
        while (!app.machine.snapshot.ready) {
            assertTrue("base simulée pas prête", System.currentTimeMillis() < end)
            idle()
        }
        layout()
    }

    /** Une mise en page comme Android la fait : mesure, placement, puis l'annonce aux écouteurs de la fenêtre. */
    private fun layout() {
        idle(2)
        repeat(3) {
            decor.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(screenH, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, 1024, screenH)
            decor.viewTreeObserver.dispatchOnGlobalLayout()
            idle()
        }
    }

    /** Le clavier sort ([px] > 0) ou rentre (0), comme Android le dit à la fenêtre : par une mise en page. */
    private fun keyboard(px: Int) {
        activity.visibleBottom = { screenH - px }
        layout()
    }

    private fun shot(name: String) {
        layout()
        val bmp = Bitmap.createBitmap(1024, screenH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        decor.draw(canvas)
        // Le clavier, que les essais n'ont pas : la zone qu'il couvre.
        val k = activity.keyboardHeight
        if (k > 0) {
            canvas.drawRect(0f, (screenH - k).toFloat(), 1024f, screenH.toFloat(), Paint().apply { color = 0xFF2A2F3A.toInt() })
            canvas.drawText("(clavier, $k px)", 440f, screenH - k / 2f, Paint().apply { color = 0xFF9AA4B2.toInt(); textSize = 26f; isAntiAlias = true })
        }
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun <T : View> all(v: View, type: Class<T>, out: ArrayList<T> = ArrayList()): List<T> {
        if (type.isInstance(v)) out += type.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), type, out)
        return out
    }

    /** Les textes [text] qui se voient. */
    private fun texts(text: String): List<TextView> = all(decor, TextView::class.java).filter { it.isShown && it.text.toString() == text }

    /** Le bouton (ou la ligne qui se touche) qui porte le texte [text]. */
    private fun button(text: String): View {
        var v: View = texts(text).lastOrNull() ?: throw AssertionError("texte absent : $text")
        while (!v.isClickable) v = v.parent as View
        return v
    }

    private fun press(v: View) {
        assertTrue("ne se voit pas", v.isShown)
        v.performClick()
        layout()
    }

    private fun star(): View = all(decor, View::class.java).single { it.isShown && it.isClickable && it.contentDescription == "Garder ce réglage" }

    private fun waitFor(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done()) {
            assertTrue("pas arrivé : $what", System.currentTimeMillis() < end)
            idle()
        }
        layout()
    }

    @Test fun aSettingIsKeptOpenedRenamedAndRemoved() {
        start()
        activity.push(ManualScreen(activity, StepMachine(seconds = 720, speed = 1, tempC = 90)))
        layout()
        press(star())
        all(decor, EditText::class.java).single { it.isShown }.setText(" Porridge ")
        shot("preset-1-nom")
        press(button("Enregistrer"))
        val saved = ManualPresets.decode(app.prefs.manualPresets).single()
        assertEquals("Porridge", saved.name)
        assertEquals(StepMachine(seconds = 720, speed = 1, tempC = 90), saved.machine)
        shot("preset-2-manuel")

        activity.back()
        activity.push(ProgramsScreen(activity))
        shot("preset-3-programmes")
        press(button("Porridge"))
        assertFalse("rien ne part tout seul", app.machine.snapshot.jobActive)
        assertEquals("Porridge", (activity.current as ManualScreen).title)
        press(star())
        press(button("Supprimer"))
        assertTrue(ManualPresets.decode(app.prefs.manualPresets).isEmpty())
        activity.back()
        layout()
        assertTrue("l'aide du Turbo revient", texts("Turbo : impulsions à vitesse maximale, sans chauffe, 3 s maximum par appui.").isNotEmpty())
    }

    @Test fun keepWarmIsOfferedAfterAHotManualCook() {
        start()
        activity.push(ManualScreen(activity, StepMachine(seconds = 5, speed = 1, tempC = 90)))
        layout()
        press(button("Démarrer"))
        waitFor("cuisson finie") { app.machine.snapshot.state == JobState.FINISHED }
        idle(10)
        shot("chaud-1-barre")
        press(button("Garder au chaud"))
        waitFor("garde au chaud") { app.machine.snapshot.let { it.state == JobState.RUNNING && it.jobTempC == 65 } }
        shot("chaud-2-en-cours")
    }

    @Test fun keepWarmIsOfferedAfterAHotRecipeOnly() {
        start()
        val hot = Recipe(id = "perso-chaud", title = "Soupe", servings = 4, source = RecipeSource.USER,
            ingredients = listOf(IngredientGroup(items = listOf(Ingredient("500", "g", "carottes")))),
            steps = listOf(Step("Cuire.", machine = StepMachine(seconds = 600, speed = 1, tempC = 100))))
        app.recipes.saveUser(hot)
        app.recipes.saveUser(hot.copy(id = "perso-froid", title = "Salade", steps = listOf(Step("Mélanger."))))
        waitFor("recettes gardées") { app.recipes.index.entries.map { it.id }.containsAll(listOf("perso-chaud", "perso-froid")) }
        activity.push(RecipeDoneScreen(activity, "perso-froid", "Salade", 600))
        layout()
        assertTrue(texts("Garder au chaud").isEmpty())
        activity.back()
        activity.push(RecipeDoneScreen(activity, "perso-chaud", "Soupe", 600))
        shot("chaud-3-fin-de-recette")
        press(button("Garder au chaud"))
        waitFor("garde au chaud") { app.machine.snapshot.let { it.state == JobState.RUNNING && it.jobTempC == 65 } }
    }

    @Test fun aModifiedVersionDoesNotOfferOfficialUpdates() {
        CustomBuild.forTests = false
        start()
        val official = Release("v9.0.0", "9.0.0", "Toque 9", "", "Toque-smart-9.0.0.apk", "https://example.invalid/t.apk", 1)
        activity.updates.known(official, newer = true)
        assertNotNull("version officielle : signalée", activity.updates.available)
        activity.updates.known(official, newer = false)
        CustomBuild.forTests = true
        activity.updates.known(official, newer = true)
        assertNull("version modifiée : pas d'offre", activity.updates.available)
        activity.push(SettingsScreen(activity, SettingsScreen.Family.UPDATES))
        shot("version-modifiee")
        assertTrue(texts("Prévenir quand une version sort").isEmpty())
        assertTrue(all(decor, TextView::class.java).any { it.isShown && "Version modifiée pour ce robot" in it.text })
    }

    /** Pendant une recette : l'étape d'après sur une ligne, puis toute la suite ; l'étape en cours ne bouge pas. */
    @Test fun nextStepsAreShownWithoutMovingTheRecipe() {
        start()
        val steps = listOf(
            Step("Mettre les carottes dans le bol.", weigh = Weigh("carottes en morceaux", 500)),
            Step("Hacher les carottes, puis racler les parois du bol avec la spatule pour ramener les morceaux vers la lame.", machine = StepMachine(seconds = 10, speed = 3)),
            Step("Verser le bouillon.", weigh = Weigh("bouillon de légumes", 700)),
            Step("Cuire la soupe.", machine = StepMachine(seconds = 1200, speed = 1, tempC = 100)),
            Step("Mixer.", machine = StepMachine(seconds = 60, speed = 8)),
            Step("Servir avec un filet de crème."),
        )
        activity.push(CookScreen(activity, Recipe(id = "perso-suite", title = "Soupe de carottes", servings = 4, source = RecipeSource.USER,
            ingredients = listOf(IngredientGroup(items = listOf(Ingredient("500", "g", "carottes")))), steps = steps), 0))
        layout()
        shot("suite-1-pesee")
        press(button("Suivant"))
        if (texts("Passer").isNotEmpty()) press(button("Passer"))
        assertTrue(texts("Ensuite : 700 g · bouillon de légumes").isNotEmpty())
        shot("suite-2-machine")
        press(button("Ensuite : 700 g · bouillon de légumes"))
        assertTrue(texts("Servir avec un filet de crème.").isNotEmpty())
        assertTrue("les étapes déjà passées n'y sont pas", texts("Mettre les carottes dans le bol.").isEmpty())
        shot("suite-3-liste")
        press(button("Fermer"))
        assertTrue("même étape", texts("Ensuite : 700 g · bouillon de légumes").isNotEmpty())
        assertFalse(app.machine.snapshot.jobActive)

        press(button("Lancer"))
        waitFor("en cours") { app.machine.snapshot.state == JobState.RUNNING }
        shot("suite-4-en-cours")
        app.machine.stop()
        idle(5)
    }

    /** Smart : une seule carte de nettoyage ; le long montre son brassage, pas les 15 min de chauffe au plus. */
    @Test fun oneCleaningCardWithThreeKinds() {
        start()
        activity.push(ProgramsScreen(activity, openOnCleaning = true))
        layout()
        assertEquals(1, texts("Nettoyage").size)
        assertTrue(texts("Prélaver").isEmpty() && texts("Nettoyage long").isEmpty())
        shot("nettoyage-1-normal")
        val line = texts("Nettoyage normal").single().parent as ViewGroup
        line.getChildAt(2).performClick()
        layout()
        assertEquals(1, texts("Nettoyage long").size)
        assertEquals(1, texts("2:15").size)
        assertEquals(1, texts("+ chauffe").size)
        assertTrue(texts("17:15").isEmpty())
        shot("nettoyage-2-long")
        line.getChildAt(0).performClick()
        line.getChildAt(0).performClick()
        layout()
        assertEquals(1, texts("Prélaver").size)
    }
}
