package app.toque.core

import app.toque.core.ai.*
import app.toque.core.json.Json
import app.toque.core.robot.RobotProfiles
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AiStreamTest {
    private val recipe = """{"title":"Dýňová \"krémová\" polévka 🎃","servings":4,"totalMinutes":35,"difficulty":1,"language":"cs",""" +
        """"ingredients":[{"name":"dýně hokkaido","qty":"800","unit":"g"},{"name":"sůl","qty":"","unit":""}],""" +
        """"steps":[{"text":"Dýni nakrájejte.","machine":null,"weigh":{"label":"dýně","grams":800},"group":"Příprava"},""" +
        """{"text":"Vařte.\nPak odpočiňte.","machine":{"seconds":1200,"speed":1,"tempC":100,"reverse":true,"accessory":"blade"},"weigh":null,"group":""}]}"""

    @Before fun robot() { RobotProfiles.active = RobotProfiles.MC_CONNECT }
    @After fun reset() { RobotProfiles.active = RobotProfiles.MC_CONNECT }

    /** Le texte coupé en petits morceaux, comme il arrive. */
    private val pieces = recipe.chunked(7)
    private fun feed(s: AiStream, vararg events: Map<String, Any?>) = events.forEach { s.line("event: x"); s.line("data: " + Json.write(it)); s.line("") }
    private fun delta(t: String) = mapOf("type" to "content_block_delta", "index" to 1, "delta" to mapOf("type" to "text_delta", "text" to t))

    @Test fun claudeWritesPieceByPieceAndTheWholeAnswerIsReadStrictly() {
        val s = AiStream(AiProviders.ANTHROPIC)
        feed(s, mapOf("type" to "message_start", "message" to mapOf("content" to emptyList<Any>(), "usage" to mapOf("input_tokens" to 12, "output_tokens" to 1))),
            mapOf("type" to "ping"), mapOf("type" to "un_evenement_nouveau"),
            mapOf("type" to "content_block_delta", "index" to 0, "delta" to mapOf("type" to "thinking_delta", "thinking" to "secret")),
            mapOf("type" to "content_block_delta", "index" to 0, "delta" to mapOf("type" to "signature_delta", "signature" to "x")))
        assertEquals("", s.text)
        for (p in pieces) { s.line("data: " + Json.write(delta(p))); assertTrue(s.line("")) }
        assertEquals(recipe, s.text)
        // Avant la fin annoncée, la réponse n'existe pas.
        assertTrue(runCatching { s.answer() }.exceptionOrNull() is java.io.IOException)
        feed(s, mapOf("type" to "message_delta", "delta" to mapOf("stop_reason" to "end_turn"), "usage" to mapOf("output_tokens" to 300)), mapOf("type" to "message_stop"))
        assertEquals(2, AiProtocol.parseRecipe(AiProtocol.anthropicText(s.answer())).steps.size)
        assertEquals("input_tokens=12 output_tokens=300", AiProtocol.usageSummary(s.answer()))
    }

    @Test fun anAnswerCutOrRefusedIsNeverARecipe() {
        for (reason in listOf("max_tokens", "refusal", "schema_enforcement_failed")) {
            val s = AiStream(AiProviders.ANTHROPIC)
            feed(s, delta(recipe), mapOf("type" to "message_delta", "delta" to mapOf("stop_reason" to reason)), mapOf("type" to "message_stop"))
            assertTrue(reason, runCatching { AiProtocol.anthropicText(s.answer()) }.isFailure)
        }
        val s = AiStream(AiProviders.ANTHROPIC)
        s.line("""data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""")
        val broken = runCatching { s.line("") }.exceptionOrNull() as AiStream.Broken
        assertEquals(529, broken.status)
        assertTrue("Overloaded" in AiProtocol.refusalText(broken.status, "Anthropic (Claude)", broken.raw))
        val g = AiStream(AiProviders.GEMINI)
        g.line("""data: [{"error":{"code":429,"message":"quota","status":"RESOURCE_EXHAUSTED"}}]""")
        assertEquals(429, (runCatching { g.line("") }.exceptionOrNull() as AiStream.Broken).status)
    }

    @Test fun geminiMistralAndOpenAiEndUpAsTheirOrdinaryAnswers() {
        for (p in listOf(AiProviders.GEMINI, AiProviders.MISTRAL)) {
            val s = AiStream(p)
            for (t in pieces) feed(s, mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to t), "finish_reason" to null))))
            feed(s, mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "stop"))),
                mapOf("choices" to emptyList<Any>(), "usage" to mapOf("total_tokens" to 9)))
            s.line("data: [DONE]"); s.line("")
            assertEquals(recipe, AiProtocol.mistralChatText(s.answer()))
            assertEquals("total_tokens=9", AiProtocol.usageSummary(s.answer()))
        }
        val cut = AiStream(AiProviders.GEMINI)
        feed(cut, mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to recipe), "finish_reason" to "length"))))
        assertTrue(runCatching { AiProtocol.mistralChatText(cut.answer()) }.isFailure)

        val o = AiStream(AiProviders.OPENAI)
        for (t in pieces) feed(o, mapOf("type" to "response.output_text.delta", "delta" to t))
        assertEquals(recipe, o.text)
        feed(o, mapOf("type" to "response.completed", "response" to mapOf("status" to "completed",
            "output" to listOf(mapOf("type" to "message", "content" to listOf(mapOf("type" to "output_text", "text" to recipe)))))))
        assertEquals(recipe, AiProtocol.responseText(o.answer()))
    }

    @Test fun theRequestOnlyGainsTheStream() {
        val body = AiProtocol.anthropicRequest("claude-haiku-5-5", "i", "x", AiProtocol.Ask.RECIPE)
        val plain = Json.parse(body) as Map<*, *>
        assertEquals(plain + ("stream" to true), Json.parse(AiStream.request(AiProviders.ANTHROPIC, body)))
        assertEquals(plain + ("stream" to true) + ("stream_options" to mapOf("include_usage" to true)), Json.parse(AiStream.request(AiProviders.GEMINI, body)))
    }

    @Test fun aRecipeCanBeReadAtAnyPointWhileItIsWritten() {
        var before = RecipeWriting()
        for (n in 0..recipe.length) {
            val w = RecipeWriting.of(recipe.take(n))
            // Ce qui est affiché ne recule ni ne change jamais : il s'allonge.
            assertTrue("$n", w.title.startsWith(before.title))
            assertEquals("$n", before.ingredients, w.ingredients.take(before.ingredients.size))
            assertTrue("$n", w.steps.size >= before.steps.size)
            before.steps.forEachIndexed { i, s -> assertTrue("$n", w.steps[i].text.startsWith(s.text)) }
            before = w
        }
        assertEquals(RecipeWriting("Dýňová \"krémová\" polévka 🎃", 4, 35, listOf("800 g dýně hokkaido", "sůl"), listOf(
            RecipeWriting.Step("Dýni nakrájejte.", "", "800 g · dýně"),
            RecipeWriting.Step("Vařte.\nPak odpočiňte.", AiProtocol.parseRecipe(recipe).steps[1].machine!!.summary))), before)
        assertEquals("Soupe", RecipeWriting.of("```json\n{\"title\":\"Sou\\u0070e\"").title)
        for (junk in listOf("", "{", "{]", "nope", "[1,2", "{\"title\":12,\"steps\":{\"a\":1}}", "{\"steps\":[1,null,{\"text\":5}]}", "{".repeat(500), "{\"a\":" + "[".repeat(500)))
            assertEquals(junk, RecipeWriting(), RecipeWriting.of(junk))
    }
}
