package app.toque

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeSource
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.robot.RobotProfiles
import app.toque.machine.MachineService
import app.toque.ui.MainActivity
import app.toque.ui.screens.CookScreen
import app.toque.ui.screens.ManualScreen
import app.toque.ui.screens.ProgramsScreen
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.Duration

/** Passage d'un écran et d'une étape à l'autre : tout finit à sa place, même interrompu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-rFR-w1024dp-h600dp-land-mdpi", application = ScreenshotApp::class)
class TransitionsTest {
    private val app get() = RuntimeEnvironment.getApplication() as ScreenshotApp
    private lateinit var activity: MainActivity
    private var activityController: ActivityController<MainActivity>? = null
    private var serviceController: ServiceController<MachineService>? = null

    @After fun tearDown() {
        runCatching { activityController?.pause()?.stop()?.destroy() }
        runCatching { serviceController?.destroy() }
        RobotProfiles.active = RobotProfiles.MC_CONNECT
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
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        pass(1_000)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun assertInPlace(v: View) {
        assertEquals(1f, v.alpha, 0f)
        assertEquals(0f, v.translationX, 0f)
    }

    private fun texts(v: View, text: String, out: ArrayList<TextView> = ArrayList()): List<TextView> {
        if (v is TextView && v.isShown && v.text.toString() == text) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), text, out)
        return out
    }

    private fun button(text: String): View {
        var v: View = texts(activity.window.decorView, text).last()
        while (!v.isClickable) v = v.parent as View
        return v
    }

    @Test fun aScreenComesFromTheRightAndTheOneBeforeFromTheLeft() {
        start()
        val home = activity.current!!
        val next = ProgramsScreen(activity)
        activity.push(next)
        assertTrue(next.view.translationX > 0f)
        pass(500)
        assertInPlace(next.view)
        activity.back()
        assertTrue(home.view.translationX < 0f)
        pass(500)
        assertInPlace(home.view)
    }

    @Test fun screensLeftHalfwayComeBackWhole() {
        start()
        val home = activity.current!!
        val a = ProgramsScreen(activity)
        activity.push(a)
        pass(60)
        activity.push(ManualScreen(activity, null))
        pass(60)
        activity.back()
        pass(500)
        assertInPlace(a.view)
        activity.push(ManualScreen(activity, null))
        pass(30)
        activity.home()
        pass(500)
        assertInPlace(home.view)
    }

    @Test fun aRefusedStartNeverLooksAllowedWhileItsStepArrives() {
        start()
        // Réglage importé, pas encore vérifié : « Lancer » est refusé, donc pâle.
        val mix = Step("Mixez.", StepMachine(seconds = 60, speed = 3), needsReview = true, reviewAlone = true)
        activity.push(CookScreen(activity, Recipe("t", "Essai", servings = 2, source = RecipeSource.IMPORTED, steps = listOf(Step("Coupez."), mix)), 0))
        pass(500)
        button("Suivant").performClick()
        val go = button("Lancer")
        assertTrue("n'arrive pas", go.translationX > 0f)
        repeat(8) {
            assertEquals(0.35f, go.alpha, 0f)
            pass(40)
        }
        assertEquals(0f, go.translationX, 0f)
    }
}
