package app.toque

import android.content.ComponentName
import app.toque.core.machine.Programs
import app.toque.core.protocol.Direction
import app.toque.ui.screens.ProgramsScreen
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.time.SunClock
import app.toque.machine.MachineService
import app.toque.ui.MainActivity
import app.toque.ui.Ui
import app.toque.ui.screens.KnobLightScreen
import app.toque.ui.screens.ManualScreen
import app.toque.ui.screens.HomeScreen
import app.toque.ui.screens.SettingsScreen
import org.junit.After
import org.junit.Assert.*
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

/** Drives the real selector and reset button, including the activity recreation they trigger. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-rFR-w1024dp-h600dp-land-mdpi", application = ScreenshotApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSettingsTest {
    private var controller: ActivityController<MainActivity>? = null
    private var service: ServiceController<MachineService>? = null
    private val app get() = RuntimeEnvironment.getApplication() as ScreenshotApp
    private val activity get() = controller!!.get()
    private val settings get() = activity.current as SettingsScreen

    @After fun cleanup() {
        controller?.pause()?.stop()?.destroy()
        service?.destroy()
        I18n.select("fr")
        Ui.setTheme("original")
        idle()
    }

    private fun idle() { shadowOf(Looper.getMainLooper()).idle() }

    private fun start() {
        val machine = Robolectric.buildService(MachineService::class.java).create().also { service = it }.get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, MachineService::class.java),
            machine.onBind(Intent(app, MachineService::class.java)))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity.push(SettingsScreen(activity, SettingsScreen.Family.SCREEN))
        layout()
    }

    private fun layout() {
        idle()
        val root = activity.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1024, 600)
        idle()
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun click(view: View, label: String) {
        var target: View = texts(view).single { it.text.toString() == label }
        while (!target.isClickable) target = target.parent as View
        assertTrue(target.performClick())
        layout()
    }

    private fun choose(id: String) {
        click(settings.view, Ui.theme.displayName)
        val popup = shadowOf(app).latestPopupWindow
        assertTrue(popup.isShowing)
        assertEquals(Ui.themes.map { it.displayName }, texts(popup.contentView).map { it.text.toString() })
        click(popup.contentView, Ui.themes.single { it.id == id }.displayName)
        assertFalse(popup.isShowing)
    }

    /** Clair le jour, sombre la nuit : deux thèmes choisis, chacun garde sa couleur, et rien ne bouge hors de l'accueil. */
    @Test fun themesFollowTheSun() {
        val zone = java.util.TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val places = listOf("Europe/Prague", "Pacific/Tahiti", "Pacific/Noumea", "America/Montreal", "Indian/Reunion").map { java.util.TimeZone.getTimeZone(it) }
        val night = places.first { SunClock.dark(now, it) }
        val day = places.first { !SunClock.dark(now, it) }
        try {
            java.util.TimeZone.setDefault(night)
            start()
            choose("clean-light")
            assertTrue(texts(settings.view).none { it.text.toString() == tr("Thème de jour") })
            // Allumé en pleine nuit : le pendant sombre du thème en place, tout de suite.
            click(settings.view, tr("Thème sombre après le coucher du soleil"))
            assertTrue(app.prefs.themeBySun)
            assertEquals("clean-dark", Ui.theme.id)
            assertEquals(listOf("clean-light", "clean-dark"), listOf(app.prefs.dayThemeId, app.prefs.nightThemeId))
            assertTrue(texts(settings.view).any { it.text.toString() == tr("Thème de jour") })
            assertTrue(texts(settings.view).any { it.text.startsWith("Aujourd'hui, lever du soleil") })
            val bitmap = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
            activity.window.decorView.draw(Canvas(bitmap))
            File("build/screenshots").mkdirs()
            File("build/screenshots/theme-soleil.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            app.prefs.accentColor = Ui.ACCENTS[2]

            // Le soleil se lève : pas dans les réglages, seulement une fois revenu à l'accueil.
            java.util.TimeZone.setDefault(day)
            activity.followSun(woke = true)
            idle()
            assertEquals("clean-dark", app.prefs.themeId)
            activity.home()
            layout()
            val before = activity
            // Un doigt vient de toucher l'écran : au prochain passage.
            activity.followSun()
            assertEquals("clean-dark", app.prefs.themeId)
            activity.followSun(woke = true)
            layout()
            assertNotSame(before, activity)
            assertEquals("clean-light", Ui.theme.id)
            assertEquals(Ui.theme.accent, Ui.ACCENT)
            assertTrue(activity.current is HomeScreen)
            // La nuit suivante, le thème sombre retrouve sa couleur.
            java.util.TimeZone.setDefault(night)
            activity.followSun(woke = true)
            layout()
            assertEquals("clean-dark", Ui.theme.id)
            assertEquals(Ui.ACCENTS[2], app.prefs.accentColor)
            // Un téléphone demande le thème clair : le robot ne le reprend pas la minute d'après.
            app.prefs.lightTheme = true
            assertFalse(app.prefs.themeBySun)
            assertFalse(app.prefs.followSun(dark = true))
        } finally {
            java.util.TimeZone.setDefault(zone)
            app.prefs.themeBySun = false
        }
    }

    @Test fun selectorPersistsEachThemeAndKeepsSettingsOpen() {
        start()
        for (id in listOf("christmas", "flat-dark", "light", "soft-classic", "red-light", "red-dark", "clean-dark", "clean-light", "original")) {
            val before = activity
            choose(id)
            assertNotSame(before, activity)
            assertEquals(id, app.prefs.themeId)
            assertEquals(id, Ui.theme.id)
            assertEquals(SettingsScreen.Family.SCREEN, settings.family)
            assertEquals(Ui.theme.accent, Ui.ACCENT)
            assertTrue(texts(settings.view).any { it.text.toString() == Ui.theme.displayName })
        }
    }

    @Test fun reselectingKeepsOverrideAndResetPreservesThemeAndKnob() {
        start()
        choose("christmas")
        app.prefs.ringLevel = 2
        app.prefs.ringStandbyLevel = 1
        activity.applyAccent(0xFF4FC3F7.toInt())
        layout()
        val before = activity
        choose("christmas")
        assertSame(before, activity)
        assertEquals(0xFF4FC3F7.toInt(), Ui.ACCENT)
        click(settings.view, tr("Réinitialiser les couleurs"))
        assertEquals("christmas", app.prefs.themeId)
        assertEquals(0, app.prefs.accentColor)
        assertEquals(Ui.theme.accent, Ui.ACCENT)
        assertEquals(2, app.prefs.ringLevel)
        assertEquals(1, app.prefs.ringStandbyLevel)
        assertEquals(SettingsScreen.Family.SCREEN, settings.family)
        val reset = activity
        click(settings.view, tr("Réinitialiser les couleurs"))
        assertSame(reset, activity)
    }

    @Test fun knobThemeResetUsesExistingScreenAndKeepsBrightness() {
        start()
        choose("christmas")
        app.prefs.knobColours = false
        app.prefs.ringTint = "pink"
        app.prefs.ringStandbyTint = "green"
        app.prefs.ringLevel = 2
        app.prefs.ringStandbyLevel = 1
        for (language in listOf("fr", "en", "es")) {
            app.prefs.language = language
            activity.applyLanguage()
            layout()
            activity.push(KnobLightScreen(activity))
            layout()
            click(activity.current!!.view, tr("Couleurs du thème"))
            assertEquals("yellow", app.prefs.ringTint)
            assertEquals("yellow", app.prefs.ringStandbyTint)
            assertEquals(2, app.prefs.ringLevel)
            assertEquals(1, app.prefs.ringStandbyLevel)
            assertFalse(app.prefs.knobColours)
            val bitmap = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
            activity.window.decorView.draw(Canvas(bitmap))
            val out = File("build/screenshots/theme-knob-$language.png")
            out.parentFile!!.mkdirs()
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            activity.back()
            layout()
        }
    }

    @Test fun softClassicRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("soft-classic")

    @Test fun christmasRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("christmas")

    @Test fun redLightRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("red-light")

    @Test fun redDarkRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("red-dark")

    @Test fun cleanDarkRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("clean-dark", "cs")

    @Test fun cleanLightRendersHomeManualAndSettingsInThreeLanguages() = renderThemeScreens("clean-light", "cs")

    // Exercise the same navigation and localized screens for both raised themes.
    private fun renderThemeScreens(themeId: String, last: String = "es") {
        start()
        choose(themeId)
        val deadline = System.currentTimeMillis() + 10000
        while (!app.machine.snapshot.ready && System.currentTimeMillis() < deadline) {
            idle()
            Thread.sleep(30)
        }
        assertTrue(app.machine.snapshot.ready)
        fun render(name: String) {
            layout()
            val bitmap = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
            activity.window.decorView.draw(Canvas(bitmap))
            val out = File("build/screenshots/$themeId-$name.png")
            out.parentFile!!.mkdirs()
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        for (language in listOf("fr", "en", last)) {
            app.prefs.language = language
            activity.applyLanguage()
            layout()
            choose(themeId)
            render("settings-$language")
            activity.home()
            assertTrue(activity.current is HomeScreen)
            render("home-$language")
            activity.push(ManualScreen(activity))
            render("manual-$language")
            if (language == "fr") {
                activity.push(ProgramsScreen(activity))
                render("programs")
                activity.back()
                app.machine.start(Programs.manual(1, 0, Direction.CLOCKWISE, 60_000)) {}
                val until = System.currentTimeMillis() + 5000
                while (!app.machine.snapshot.running && System.currentTimeMillis() < until) { idle(); Thread.sleep(30) }
                render("running")
                app.machine.stop()
                while (app.machine.snapshot.running && System.currentTimeMillis() < until + 5000) { idle(); Thread.sleep(30) }
            }
            assertEquals(themeId, app.prefs.themeId)
            assertEquals(Ui.theme.accent, Ui.ACCENT)
        }
    }

    @Test fun namesAndResetAreTranslatedWithoutChangingThemeIdentity() {
        start()
        choose("christmas")
        val labels = mapOf("fr" to "Réinitialiser les couleurs", "en" to "Reset colours", "es" to "Restablecer colores")
        for ((language, reset) in labels) {
            app.prefs.language = language
            activity.applyLanguage()
            layout()
            assertEquals("christmas", app.prefs.themeId)
            assertTrue(texts(settings.view).any { it.text.toString() == reset })
            choose("christmas")
            // Save native renders for review at the robot's screen dimensions.
            val bitmap = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
            activity.window.decorView.draw(Canvas(bitmap))
            val out = File("build/screenshots/theme-settings-$language.png")
            out.parentFile!!.mkdirs()
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
