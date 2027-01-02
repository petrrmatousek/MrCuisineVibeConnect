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
import app.toque.core.recipes.ManualPreset
import app.toque.core.recipes.ManualPresets
import app.toque.core.recipes.StepMachine
import app.toque.core.robot.Feature
import app.toque.core.robot.RobotProfiles
import app.toque.core.update.Release
import app.toque.machine.MachineService
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.StockPictures
import app.toque.ui.Ui
import app.toque.ui.screens.CookScreen
import app.toque.ui.screens.ManualScreen
import app.toque.ui.screens.MealieLinkScreen
import app.toque.ui.screens.ProgramScreen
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
        // Une cuisson manuelle ordinaire n'a pas d'étoile ; un réglage gardé l'a, pour le renommer ou le supprimer.
        activity.push(ManualScreen(activity))
        layout()
        assertTrue(all(decor, View::class.java).none { it.isShown && it.contentDescription == "Garder ce réglage" })
        activity.back()
        app.prefs.manualPresets = ManualPresets.encode(listOf(ManualPreset("Bouillie", StepMachine(seconds = 720, speed = 1, tempC = 90))))
        activity.push(ManualScreen(activity, StepMachine(seconds = 720, speed = 1, tempC = 90), presetName = "Bouillie"))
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

    /** Fin estimée : le temps des gestes en fait partie, et un repos entamé ne recommence pas à chaque seconde. */
    @Test fun theEstimatedEndCountsTheWorkBetweenSteps() {
        start()
        val steps = listOf(
            Step("Verser l'eau.", weigh = Weigh("eau", 500)),
            Step("Éplucher les pommes de terre."),
            Step("Cuire.", machine = StepMachine(seconds = 600, speed = 1, tempC = 100)),
            Step("Laisser reposer 10 min."),
        )
        activity.push(CookScreen(activity, Recipe(id = "perso-fin", title = "Purée", totalMinutes = 26, source = RecipeSource.USER, steps = steps), 0))
        layout()
        fun end(): Int = all(decor, TextView::class.java).single { it.isShown && it.text.startsWith("fin estimée vers") }.text.toString()
            .substringAfterLast(' ').split(':').let { it[0].toInt() * 60 + it[1].toInt() }
        fun saidIn(): Int {
            val now = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
            return Math.floorMod(end() - now, 24 * 60)
        }
        // 20 min écrites et 6 min de gestes ; sans eux, l'écran disait 20.
        assertTrue("dans ${saidIn()} min", saidIn() in 25..26)
        press(button("Suivant"))
        if (texts("Passer").isNotEmpty()) press(button("Passer"))
        assertTrue("dans ${saidIn()} min", saidIn() in 22..23)
        press(button("Suivant"))
        if (texts("Passer").isNotEmpty()) press(button("Passer"))
        assertTrue("dans ${saidIn()} min", saidIn() in 19..20)
        press(button("Suivant"))
        if (texts("Passer").isNotEmpty()) press(button("Passer"))
        assertTrue("dans ${saidIn()} min", saidIn() in 9..10)
        // Quatre minutes de repos plus tard (l'horloge des essais avance seule, l'heure affichée non).
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(4))
        waitFor("repos entamé, dans ${saidIn()} min") { saidIn() in 5..6 }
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

    /** Smart : un seul nettoyage ; le long montre son brassage, pas les 15 min de chauffe au plus. */
    @Test fun oneCleaningWithThreeKinds() {
        start()
        activity.push(ProgramsScreen(activity))
        layout()
        assertEquals(1, texts("Nettoyage").size)
        assertTrue(texts("Prélaver").isEmpty() && texts("Nettoyage long").isEmpty())
        activity.home()
        // Fin de recette : son écran s'ouvre tout de suite, même masqué dans la grille.
        app.prefs.hiddenPrograms = setOf("CLEANING")
        activity.push(ProgramsScreen.forCleaning(activity))
        layout()
        assertTrue(activity.current is ProgramScreen)
        assertTrue(texts("Nettoyage normal").single().isSelected)
        shot("nettoyage-1-normal")
        press(button("Nettoyage long"))
        assertEquals(1, texts("2:15").size)
        assertEquals(1, texts("+ chauffe").size)
        assertFalse("durée fixe", described("+").isEnabled)
        assertTrue(texts("17:15").isEmpty())
        shot("nettoyage-2-long")
        press(button("Prélaver"))
        assertEquals(1, texts("1:30").size)
        press(button("Nettoyage normal"))
        press(described("+"))
        assertEquals(1, texts("1:45").size)
        app.prefs.hiddenPrograms = emptySet()
        assertFalse(app.machine.snapshot.busy)
    }

    private fun described(d: String): View = all(decor, View::class.java).single { it.isShown && it.contentDescription == d }

    /** Smart : chaque sorte de riz règle la durée, qui reste réglable ; rien ne part sans « Démarrer ». */
    @Test fun theKindOfRiceSetsTheTime() {
        start()
        activity.push(ProgramsScreen(activity))
        layout()
        shot("programmes-grille")
        press(button("Cuire du riz"))
        assertTrue(activity.current is ProgramScreen)
        shot("programme-riz")
        for ((kind, minutes) in listOf("Étuvé (parboiled)" to 30, "Long blanc" to 25, "Basmati" to 22, "Jasmin" to 22,
            "Sushi" to 22, "Basmati et sauvage" to 28, "Complet" to 40)) {
            press(button(kind))
            assertTrue(kind, texts(kind).single().isSelected)
            assertEquals(kind, 1, texts("$minutes").size)
        }
        press(button("Basmati"))
        press(described("+"))
        assertEquals(1, texts("23").size)
        assertFalse(app.machine.snapshot.busy)
        press(button("Démarrer"))
        waitFor("cuisson") { app.machine.snapshot.jobActive }
        assertEquals(23 * 60_000L, app.machine.snapshot.totalMs)
        shot("programme-riz-en-cours")
    }

    /** Durée et température : la molette règle la ligne qu'on a touchée, la durée d'abord. */
    @Test fun theKnobSetsTheLineThatWasTouched() {
        start()
        activity.push(ProgramsScreen(activity))
        layout()
        press(button("Sous-vide"))
        val screen = activity.current as ProgramScreen
        assertEquals(1, texts("1:00").size)
        assertEquals(1, texts("60").size)
        screen.onKnob(1)
        layout()
        assertEquals("durée", 1, texts("1:15").size)
        assertEquals(1, texts("60").size)
        press(button("Température"))
        screen.onKnob(1)
        layout()
        assertEquals("durée inchangée", 1, texts("1:15").size)
        assertTrue("température", texts("60").isEmpty())
        press(described("Température −"))
        assertEquals(1, texts("60").size)
        press(described("−"))
        screen.onKnob(1)
        layout()
        assertEquals("la durée a repris la molette", 1, texts("1:15").size)
        assertEquals(1, texts("60").size)
        assertFalse(app.machine.snapshot.busy)
        press(button("Démarrer"))
        waitFor("cuisson") { app.machine.snapshot.jobActive }
        assertEquals(75 * 60_000L, app.machine.snapshot.totalMs)
    }

    /** Un appui sur la durée ouvre le pavé ; la durée tapée reste dans les bornes du programme. */
    @Test fun aLoneTimeIsTypedWithinItsBounds() {
        start()
        activity.push(ProgramsScreen(activity))
        layout()
        press(button("Cuire des œufs"))
        for ((digits, shown) in listOf("1200" to "12", "4500" to "20")) {
            press(button("Durée"))
            for (d in digits) press(button(d.toString()))
            press(button("Valider"))
            assertEquals(digits, 1, texts(shown).size)
        }
        assertFalse(app.machine.snapshot.busy)
    }

    /** Toute la grille se voit d'un coup, et chaque écran de programme montre « Démarrer » en entier. */
    @Test fun everyProgramOpensWithItsStartInSight() {
        start()
        val grid = ProgramsScreen(activity)
        activity.push(grid)
        layout()
        val names = ProgramsScreen.features().map { it.label }
        val seen = android.graphics.Rect()
        for (n in names) {
            val t = described(n)
            assertTrue(n, t.getGlobalVisibleRect(seen))
            assertEquals("$n coupé", t.height, seen.height())
        }
        for (n in names) {
            press(described(n))
            val go = button("Démarrer")
            assertTrue(n, go.getGlobalVisibleRect(seen))
            assertEquals("$n : « Démarrer » coupé", go.height, seen.height())
            shot("programme-" + n.lowercase().replace(Regex("[^a-z]+"), "-"))
            activity.back()
            layout()
            assertTrue(activity.current === grid)
        }
    }

    /** La grille garde ses dessins ; un programme ouvert montre sa photo de l'appli d'origine quand elle est là, sinon son dessin. */
    @Test fun aProgramShowsItsStockPictureOnceOpened() {
        val before = StockPictures.source
        fun pictures() = all(decor, android.widget.ImageView::class.java).filter { it.drawable is android.graphics.drawable.BitmapDrawable && it.isShown }
        try {
            start()
            StockPictures.forget()
            activity.push(ProgramsScreen(activity))
            layout()
            waitFor("dessins") { all(decor, Icon::class.java).count { it.isShown } >= 13 }
            assertEquals(0, pictures().size)
            activity.back()
            StockPictures.forget()
            // Pour relire à l'œil avec les vraies photos : leur dossier, hors du dépôt.
            val real = System.getenv("TOQUE_STOCK_PICTURES")
            StockPictures.source = { _, name ->
                if (real != null) File(real, "lib_res_png_manual_home_$name.png").inputStream()
                else if (name == "kettle") null
                else java.io.ByteArrayOutputStream().also { o ->
                    val b = Bitmap.createBitmap(465, 465, Bitmap.Config.ARGB_8888)
                    Canvas(b).drawCircle(232f, 232f, 205f, Paint().apply { color = 0xFF7FA650.toInt(); isAntiAlias = true })
                    b.compress(Bitmap.CompressFormat.PNG, 100, o)
                }.toByteArray().inputStream()
            }
            val grid = ProgramsScreen(activity)
            activity.push(grid)
            layout()
            idle(5)
            layout()
            assertEquals("la grille reste en dessins", 0, pictures().size)
            assertTrue(all(decor, Icon::class.java).count { it.isShown } >= 13)
            val seen = android.graphics.Rect()
            for (n in ProgramsScreen.features().map { it.label }) {
                val t = described(n)
                assertTrue(n, t.getGlobalVisibleRect(seen))
                assertEquals("$n coupé", t.height, seen.height())
            }
            for (n in listOf("Trancheuse-râpe", "Cuire du riz")) {
                press(described(n))
                waitFor("photo de $n") { pictures().isNotEmpty() }
                shot("programme-photo-" + n.lowercase().replace(Regex("[^a-z]+"), "-"))
                activity.back()
                layout()
            }
            if (real == null) {
                press(described("Chauffer l'eau"))
                idle(5)
                assertEquals("sans photo, le dessin", 0, pictures().size)
            }
        } finally {
            StockPictures.source = before
            StockPictures.forget()
        }
    }

    /** Le gobelet : chaque programme du Smart dit s'il reste sur le couvercle ; rissoler et râper s'en passent. */
    @Test fun everyProgramSaysWhatToDoWithTheCup() {
        start()
        for (f in ProgramsScreen.features()) {
            val (on, text) = ProgramScreen.cup(f)!!
            assertEquals(f.name, f.name != "TOAST" && f.name != "SLICER", on)
            activity.push(ProgramsScreen(activity))
            layout()
            press(described(f.label))
            assertEquals(f.name, 1, texts(text).size)
            activity.back()
            activity.back()
            layout()
        }
    }

    /** Réchauffer et épaissir sont à Toque : leur photo est dans l'APK, sans l'appli d'origine. */
    @Test fun toquesOwnProgramsBringTheirPicture() {
        val before = StockPictures.source
        try {
            StockPictures.source = { _, _ -> null }
            StockPictures.forget()
            start()
            for (f in listOf(Feature.REHEAT, Feature.THICKEN)) {
                activity.push(ProgramsScreen(activity))
                layout()
                press(described(f.label))
                waitFor("photo de ${f.name}") {
                    all(decor, android.widget.ImageView::class.java).any { it.drawable is android.graphics.drawable.BitmapDrawable && it.isShown }
                }
                activity.back()
                activity.back()
                layout()
            }
        } finally {
            StockPictures.source = before
            StockPictures.forget()
        }
    }

    /** Barre du haut : la balance s'ouvre à côté du minuteur et rend l'écran d'où l'on vient ; absente là où elle ferait perdre une saisie. */
    @Test fun theTopBarOpensTheScale() {
        start()
        fun scale() = all(decor, Icon::class.java).filter { it.isShown && it.contentDescription == "Balance" }
        val programs = ProgramsScreen(activity)
        activity.push(programs)
        layout()
        val b = scale().single()
        val timer = all(decor, Icon::class.java).single { it.isShown && it.contentDescription == "Minuteur" }
        assertEquals(timer.top, b.top)
        assertTrue(b.left >= timer.right)
        b.performClick()
        b.performClick()
        layout()
        assertEquals("Balance", activity.current!!.title)
        assertEquals(0, scale().size)
        activity.back()
        layout()
        assertTrue(activity.current === programs)
        activity.push(MealieLinkScreen(activity))
        layout()
        assertEquals(0, scale().size)
    }

    /** Cuisson manuelle : la ligne touchée va à la molette, un second appui ouvre le pavé ; Pause et Stop prennent la place de « Démarrer ». */
    @Test fun manualCookingSetsTheLineThatWasTouched() {
        start()
        val manual = ManualScreen(activity, StepMachine(seconds = 600, tempC = 90, speed = 2))
        activity.push(manual)
        layout()
        fun line(name: String): View = texts(name).single().parent as View
        manual.onKnob(1)
        layout()
        assertEquals(0, texts("10:00").size)
        press(line("Température"))
        manual.onKnob(1)
        layout()
        assertEquals(1, texts("95").size)
        press(described("Vitesse +"))
        assertEquals(1, texts("3").size)
        press(line("Vitesse"))
        assertNotNull("pavé", texts("Annuler").firstOrNull())
        activity.closeOverlay()
        layout()
        // Turbo ne bouge pas sous le doigt quand « Relâchez pour arrêter » et Stop apparaissent.
        val turbo = texts("Turbo").single().parent as View
        fun place() = android.graphics.Rect().also { turbo.getGlobalVisibleRect(it) }
        val before = place()
        manual.onSnapshot(app.machine.snapshot.copy(turboActive = true))
        layout()
        assertEquals(before, place())
        assertTrue(described("Arrêter").isShown)
    }

    /** Molette : tourner choisit, appuyer ouvre ; un double appui n'a rien lancé, l'appui suivant démarre. */
    @Test fun theKnobOpensThenStarts() {
        start()
        val grid = ProgramsScreen(activity)
        activity.push(grid)
        layout()
        grid.onKnob(1)
        grid.onKnob(1)
        grid.onKnobPress()
        layout()
        val open = activity.current
        assertTrue(open is ProgramScreen)
        open!!.onKnobPress()
        layout()
        assertFalse("double appui", app.machine.snapshot.busy)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        open.onKnobPress()
        waitFor("démarré") { app.machine.snapshot.jobActive }
        open.onKnobLongPress()
        layout()
        assertTrue(activity.current === grid)
    }
}
