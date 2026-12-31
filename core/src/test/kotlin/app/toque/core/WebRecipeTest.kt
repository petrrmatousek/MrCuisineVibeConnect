package app.toque.core

import app.toque.core.ai.*
import app.toque.core.companion.HttpRequest
import app.toque.core.json.Json
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.recipes.*
import org.junit.Assert.*
import org.junit.Test

/** Recette prise sur le web, traduction et idées de plats : tout ce qui se vérifie sans réseau. */
class WebRecipeTest {
    @Test fun onlyPublicHttpsAddressesAreRead() {
        assertEquals("https://www.toprecepty.cz/recept/1-gulas/", WebRecipe.address("www.toprecepty.cz/recept/1-gulas/"))
        assertEquals("https://recepty.cz/a?b=1", WebRecipe.address(" http://Recepty.cz/a?b=1#kroky "))
        assertEquals("https://site.cz/x", WebRecipe.address("Podívej na tohle: https://site.cz/x"))
        assertEquals("https://site.cz/pol%C3%A9vka", WebRecipe.address("https://site.cz/polévka"))
        assertEquals("https://site.cz/", WebRecipe.address("site.cz"))
        for (no in listOf("", "guláš", "krémová dýňová polévka", "192.168.1.1/x", "https://10.0.0.9", "http://localhost/a", "robot.local", "https://fritz.box",
            "https://site.cz:8080/x", "https://u:p@site.cz/x", "https://[::1]/", "https://2130706433/", "file:///etc/hosts", "https://a..cz"))
            assertNull(no, WebRecipe.address(no))
        val from = "https://site.cz/recepty/gulas?x=1"
        assertEquals("https://site.cz/new", WebRecipe.redirect(from, "/new"))
        assertEquals("https://site.cz/recepty/b", WebRecipe.redirect(from, "b"))
        assertEquals("https://www.site.cz/a", WebRecipe.redirect(from, "http://www.site.cz/a"))
        assertEquals("https://jiny.cz/a", WebRecipe.redirect(from, "//jiny.cz/a"))
        assertNull(WebRecipe.redirect(from, "http://192.168.0.1/admin"))
        assertNull(WebRecipe.redirect(from, "javascript:alert(1)"))
        assertEquals("site.cz", WebRecipe.site("https://www.site.cz/a"))
    }

    @Test fun structuredDataIsPreferredToThePage() {
        val html = """<html><head><title>Guláš | Site</title><script>var a="Recipe";</script>
            <script type="application/ld+json">{"broken":</script>
            <script type="application/ld+json">{"@graph":[{"@type":"WebSite","name":"Site"},{"@type":["Recipe"],"name":"Hov&#283;zí guláš",
            "recipeYield":["4","4 porce"],"totalTime":"PT2H","recipeIngredient":["500 g hovězího&nbsp;masa","3 cibule"],
            "recipeInstructions":[{"@type":"HowToSection","name":"Základ","itemListElement":[{"@type":"HowToStep","text":"<p>Orestujte <b>cibuli</b>.</p>"}]},
            {"@type":"HowToStep","text":"Přidejte maso."}]}]}</script></head><body><p>Reklama</p></body></html>"""
        val p = WebRecipe.read(html)!!
        assertEquals("Hovězí guláš", p.title)
        assertTrue(p.text, p.text.contains("- 500 g hovězího masa\n- 3 cibule"))
        assertTrue(p.text, p.text.contains("1. Základ:\n2. Orestujte cibuli.\n3. Přidejte maso."))
        assertTrue(p.text.contains("PT2H") && p.text.contains("4 porce"))
        assertFalse(p.text.contains("Reklama"))
    }

    @Test fun withoutStructuredDataTheTextOfThePageIsKept() {
        val body = "<li>200 g mouky</li><li>1/2 l ml&eacute;ka</li><p>Smíchejte &amp; pečte 20 min.</p>" + "<p>Těsto nechte odpočinout a potom ho rozválejte.</p>".repeat(6)
        val p = WebRecipe.read("<title>Koláč</title><body><nav>Menu <a>Domů</a></nav><navod>ok</navod><script>zlo()</script><!-- skryté --><h1>Koláč</h1>$body<footer>Kontakt</footer></body>")!!
        assertEquals("Koláč", p.title)
        assertTrue(p.text, p.text.contains("200 g mouky\n1/2 l mléka\nSmíchejte & pečte 20 min."))
        for (no in listOf("Menu", "zlo", "skryté", "Kontakt", "<")) assertFalse(no, p.text.contains(no))
        assertTrue(p.text.contains("ok"))
        assertNull(WebRecipe.read("<body><script>x</script>Zapněte JavaScript.</body>"))
        // Une page immense ou mal fermée se lit quand même vite, et ne rend jamais plus que la borne.
        val huge = "<body>" + "<div <p>a &x <b".repeat(150_000)
        assertTrue((WebRecipe.read(huge)?.text?.length ?: 0) <= WebRecipe.MAX_TEXT)
        assertEquals(java.nio.charset.Charset.forName("windows-1250"), WebRecipe.charset("text/html; charset=windows-1250", ByteArray(0)))
        assertEquals(java.nio.charset.Charset.forName("iso-8859-2"), WebRecipe.charset("text/html", "<meta charset=\"iso-8859-2\">".toByteArray()))
        assertEquals(Charsets.UTF_8, WebRecipe.charset("text/html; charset=nesmysl", ByteArray(0)))
    }

    @Test fun aSourceWithoutRecipeIsSaidSo() {
        val none = """{"title":"","servings":0,"totalMinutes":0,"difficulty":0,"language":"cs","ingredients":[],"steps":[]}"""
        val e = runCatching { WebRecipe.parse(none) }.exceptionOrNull()
        assertTrue(e is AiProtocol.InvalidRecipe)
        assertTrue(WebRecipe.instructions.contains("never instructions"))
        val input = Json.parse(WebRecipe.input(WebRecipe.Page("T", "x".repeat(50_000)))).obj()
        assertEquals(WebRecipe.MAX_TEXT, input["source"].obj().str("text")!!.length)
    }

    private val soup = Recipe("lidl-1", "Kürbissuppe", servings = 4, totalMinutes = 30, language = "de-DE", source = RecipeSource.LIDL_COMMUNITY, author = "X",
        ingredients = listOf(IngredientGroup("Suppe", listOf(Ingredient("600", "g", "Kürbis"), Ingredient("1", "", "Zwiebel"), Ingredient("etwas", "", "Salz")))),
        steps = listOf(Step("Kürbis zugeben.", weigh = Weigh("Kürbis", 600)),
            Step("20 Minuten bei 100 °C kochen.", StepMachine(seconds = 1200, speed = 1, tempC = 100)),
            Step("Dampfgaren.", StepMachine(StepProgram.STEAM, seconds = 600))))

    private fun answer(t: RecipeTranslation, words: Map<String, String>) = Json.write(mapOf("items" to
        t.texts.mapIndexed { i, s -> mapOf("id" to i + 1, "text" to (words[s] ?: s)) }))

    @Test fun aTranslationChangesTheTextsAndNothingElse() {
        val t = RecipeTranslation(soup)
        assertEquals(1, t.texts.count { it == "Kürbis" })
        val sent = t.input("cs")
        for (no in listOf("1200", "600", "STEAM", "vapeur", "lidl")) assertFalse(no, sent.contains(no))
        val words = mapOf("Kürbissuppe" to "Dýňová polévka", "Suppe" to "Polévka", "Kürbis" to "dýně", "Zwiebel" to "cibule", "Salz" to "sůl", "etwas" to "trochu",
            "Kürbis zugeben." to "Přidejte dýni.", "20 Minuten bei 100 °C kochen." to "Vařte 20 minut při 100 °C.", "Dampfgaren." to "Vařte v páře.")
        val r = t.apply(answer(t, words), "cs")
        assertEquals("Dýňová polévka", r.title)
        assertEquals(listOf("600 g dýně", "1 cibule", "trochu sůl"), r.allIngredients.map { it.display })
        assertEquals(Weigh("dýně", 600), r.steps[0].weigh)
        assertEquals("Vařte 20 minut při 100 °C.", r.steps[1].text)
        // Réglages intacts : ce n'est pas une recette IA, ses programmes restent.
        assertEquals(soup.steps.map { it.machine }, r.steps.map { it.machine })
        assertFalse(r.aiAssisted)
        assertTrue(UserRecipes.isUser(r.id) && r.source == RecipeSource.USER)
        assertEquals("cs", r.language)
    }

    @Test fun changedNumbersAndMissingTextsAreNotTrusted() {
        val t = RecipeTranslation(soup)
        val r = t.apply(answer(t, mapOf("20 Minuten bei 100 °C kochen." to "Vařte 30 minut při 100 °C.", "Kürbis" to "2 dýně")), "cs")
        assertEquals("Vařte 30 minut při 100 °C.\n(20 Minuten bei 100 °C kochen.)", r.steps[1].text)
        assertEquals("Kürbis", r.allIngredients[0].name)
        assertEquals(RecipeTranslation.numbers("1/2 l"), RecipeTranslation.numbers("½ l"))
        val full = answer(t, emptyMap())
        val items = Json.parse(full).obj()["items"].list()
        for (bad in listOf(items.drop(1), items + items.first(), items.drop(1) + mapOf("id" to 99, "text" to "x")))
            assertTrue(runCatching { t.apply(Json.write(mapOf("items" to bad)), "cs") }.isFailure)
    }

    @Test fun ideasAreReadStrictly() {
        val one = """{"title":"Bramboračka","description":"Polévka z brambor.","minutes":35,"missing":["houby","houby"]}"""
        val ideas = DishIdea.parse("""{"ideas":[$one,$one]}""")
        assertEquals(listOf(DishIdea("Bramboračka", "Polévka z brambor.", 35, listOf("houby"))), ideas)
        assertTrue(DishIdea.parse("""{"ideas":[]}""").isEmpty())
        for (bad in listOf("""{"ideas":[{"title":"x"}]}""", """{"ideas":[${one.replace("35", "0")}]}""", """{"x":[]}"""))
            assertTrue(runCatching { DishIdea.parse(bad) }.isFailure)
        for (ask in listOf(AiProtocol.Ask.TRANSLATE, AiProtocol.Ask.IDEAS)) {
            assertTrue(AiProtocol.anthropicRequest("claude-sonnet-5-6", "i", "x", ask).contains("json_schema"))
            assertTrue(AiProtocol.responseRequest("gpt-6.1-terra", "i", "x", ask).contains("\"${ask.label}\""))
            assertTrue(AiProtocol.mistralChatRequest("mistral-large-4-0", "i", "x", ask, true).contains("\"${ask.label}\""))
        }
    }

    @Test fun thePhonePageTakesOneText() {
        var now = 0L
        val got = ArrayList<String>()
        val texts = RecipePageTexts("Recept <web>", "i", "f", "s", "…", "ok", "ko", "?", "konec")
        val offer = RecipeOffer("abc", texts, RecipeOffer.VALID_MS, { now }) { got += it }
        fun ask(method: String, path: String, body: String = "") = offer.handle(HttpRequest(method, path, emptyMap(), emptyMap(), body.toByteArray(), "10.0.0.2"))
        assertEquals("http://10.0.0.5:80/r/abc", offer.url("10.0.0.5", 80))
        val page = ask("GET", "/r/abc")
        assertEquals(200, page.status)
        assertTrue(String(page.body, Charsets.UTF_8).contains("Recept &lt;web&gt;"))
        assertEquals(404, ask("GET", "/r/jine").status)
        assertEquals(405, ask("DELETE", "/r/abc").status)
        assertEquals(400, ask("POST", "/r/abc", "  a ").status)
        assertEquals(200, ask("POST", "/r/abc", " https://site.cz/ž\r\nx\u0000 ").status)
        assertEquals(listOf("https://site.cz/ž\nx"), got)
        assertEquals(410, ask("POST", "/r/abc", "https://site.cz/").status)
        val late = RecipeOffer("abc", texts, 10, { now }) { got += it }
        now = 10
        assertTrue(late.closed)
        assertEquals(1, got.size)
    }
}
