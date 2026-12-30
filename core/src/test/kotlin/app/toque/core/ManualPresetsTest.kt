package app.toque.core

import app.toque.core.recipes.ManualPreset
import app.toque.core.recipes.ManualPresets
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.endsHotInBowl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Réglages de cuisson manuelle gardés sous un nom, et recettes qui finissent chaudes. */
class ManualPresetsTest {
    private val porridge = ManualPreset("Kaše", StepMachine(seconds = 720, speed = 1, tempC = 90, reverse = true))
    private val soup = ManualPreset("Soupe", StepMachine(seconds = 1200, speed = 2, tempC = 100))

    @Test fun savedListReadsBackTheSame() {
        val all = listOf(porridge, soup)
        assertEquals(all, ManualPresets.decode(ManualPresets.encode(all)))
        assertEquals(emptyList<ManualPreset>(), ManualPresets.decode(""))
    }

    @Test fun unreadableEntriesAreIgnored() {
        assertEquals(emptyList<ManualPreset>(), ManualPresets.decode("{pas du json"))
        assertEquals(emptyList<ManualPreset>(), ManualPresets.decode("{}"))
        val steam = ManualPreset("Vapeur", StepMachine(program = StepProgram.STEAM, seconds = 600))
        val empty = ManualPreset("Vide", StepMachine(seconds = 0, speed = 1))
        assertEquals(listOf(soup), ManualPresets.decode(ManualPresets.encode(listOf(steam, empty, porridge.copy(name = "  "), soup))))
    }

    @Test fun saveReplacesRenamesAndRemoves() {
        val all = listOf(porridge, soup)
        val longer = porridge.copy(machine = porridge.machine.copy(seconds = 900))
        assertEquals("même nom, autre casse", listOf(longer.copy(name = "kaše"), soup), ManualPresets.with(all, longer.copy(name = "kaše")))
        assertEquals("renommé à sa place", listOf(longer.copy(name = "Ranní kaše"), soup), ManualPresets.with(all, longer.copy(name = "Ranní kaše"), "Kaše"))
        assertEquals("renommé comme un autre : un seul reste", listOf(longer.copy(name = "Soupe")), ManualPresets.with(all, longer.copy(name = "Soupe"), "Kaše"))
        assertEquals(listOf(soup), ManualPresets.without(all, "kaše"))
        assertNull(ManualPresets.find(all, "Riz"))
    }

    @Test fun listAndNamesAreLimited() {
        val full = List(ManualPresets.MAX) { porridge.copy(name = "R$it") }
        assertNull(ManualPresets.with(full, soup))
        assertEquals("un réglage déjà gardé se remplace, même liste pleine", ManualPresets.MAX, ManualPresets.with(full, soup, "R3")!!.size)
        assertEquals("a b", ManualPresets.cleanName("  a \n b "))
        assertEquals(ManualPresets.MAX_NAME, ManualPresets.cleanName("x".repeat(60)).length)
    }

    @Test fun onlyARecipeEndingHotInTheBowlOffersKeepWarm() {
        fun recipe(vararg m: StepMachine?) = Recipe(id = "r", title = "R", steps = m.map { Step("…", machine = it) })
        val simmer = StepMachine(seconds = 600, speed = 1, tempC = 100)
        assertTrue(recipe(simmer, null).endsHotInBowl())
        assertTrue("une impulsion Turbo ne refroidit rien", recipe(simmer, StepMachine(program = StepProgram.TURBO, pulses = 2)).endsHotInBowl())
        assertFalse("mixé à froid ensuite", recipe(simmer, StepMachine(seconds = 30, speed = 8)).endsHotInBowl())
        assertFalse(recipe(StepMachine(seconds = 600, speed = 1, tempC = 50)).endsHotInBowl())
        assertFalse(recipe(StepMachine(program = StepProgram.STEAM, seconds = 1200, tempC = 120)).endsHotInBowl())
        assertFalse(recipe(null).endsHotInBowl())
    }
}
