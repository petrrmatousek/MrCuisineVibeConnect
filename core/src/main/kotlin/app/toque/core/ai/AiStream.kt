package app.toque.core.ai

import app.toque.core.json.Json
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str

/**
 * Une réponse lue à mesure qu'elle s'écrit (« server-sent events »). Chaque service a ses événements ; une fois la
 * réponse finie, [answer] la rend sous la forme d'une réponse ordinaire, relue par les mêmes fonctions strictes
 * ([AiProtocol.anthropicText], [AiProtocol.mistralChatText], [AiProtocol.responseText]) : ce qui s'est affiché en route
 * n'est jamais cru.
 */
class AiStream(private val provider: AiProvider) {
    /** Le service a signalé une faute en cours de réponse ; [raw] : son motif, comme dans un refus ordinaire. */
    class Broken(val status: Int, val raw: String) : Exception()

    private val out = StringBuilder()
    private val data = StringBuilder()
    private var stop: String? = null
    private val usage = LinkedHashMap<String, Any?>()
    private var whole: Map<String, Any?>? = null
    private var ended = false

    /** Le texte reçu jusqu'ici (du JSON inachevé, tant que la réponse n'est pas finie). */
    val text: String get() = out.toString()
    val length: Int get() = out.length

    /** Une ligne du flux, sans sa fin de ligne. Rend vrai si du texte est arrivé. */
    fun line(line: String): Boolean {
        if (line.isEmpty()) return flush()
        // Les noms d'événements sont repris dans les données ; les commentaires (« : ») ne disent rien.
        if (line.startsWith("data:")) {
            if (data.isNotEmpty()) data.append('\n')
            data.append(line, if (line.startsWith("data: ")) 6 else 5, line.length)
        }
        return false
    }

    /** La réponse entière, comme si elle était arrivée d'un bloc ; une erreur si le flux s'est arrêté avant la fin. */
    fun answer(): String {
        flush()
        if (!ended) throw java.io.IOException("flux interrompu")
        whole?.let { return Json.write(it) }
        return Json.write(if (provider === AiProviders.ANTHROPIC)
            mapOf("content" to listOf(mapOf("type" to "text", "text" to text)), "stop_reason" to stop, "usage" to usage)
        else mapOf("choices" to listOf(mapOf("finish_reason" to stop, "message" to mapOf("content" to text))), "usage" to usage))
    }

    private fun flush(): Boolean {
        if (data.isEmpty()) return false
        val raw = data.toString()
        data.setLength(0)
        if (raw.trim() == "[DONE]") { ended = ended || stop != null; return false }
        val before = out.length
        val parsed = Json.parse(raw)
        // Google met parfois son erreur seule dans une liste.
        val m = ((parsed as? List<*>)?.firstOrNull() ?: parsed).obj()
        if (m.str("type") == "error" || m["error"] is Map<*, *>) throw Broken(status(raw), raw)
        when {
            provider === AiProviders.ANTHROPIC -> anthropic(m)
            provider === AiProviders.OPENAI -> openai(m)
            else -> chat(m)
        }
        return out.length > before
    }

    private fun status(raw: String) = when {
        "rate_limit" in raw || "RESOURCE_EXHAUSTED" in raw -> 429
        "overloaded" in raw || "UNAVAILABLE" in raw -> 529
        else -> 500
    }

    /** La réflexion (« thinking ») et les événements inconnus sont laissés de côté. */
    private fun anthropic(m: Map<String, Any?>) {
        when (m.str("type")) {
            "message_start" -> ((m["message"] as? Map<*, *>)?.get("usage") as? Map<*, *>)?.let { count(it) }
            "content_block_delta" -> m["delta"].obj().let { if (it.str("type") == "text_delta") out.append(it.str("text").orEmpty()) }
            "message_delta" -> {
                m["delta"].obj().str("stop_reason")?.let { stop = it }
                (m["usage"] as? Map<*, *>)?.let { count(it) }
            }
            "message_stop" -> ended = true
        }
    }

    private fun openai(m: Map<String, Any?>) {
        when (m.str("type")) {
            "response.output_text.delta" -> out.append(m.str("delta").orEmpty())
            // Le dernier événement porte toute la réponse, son état et ses jetons.
            "response.completed", "response.incomplete", "response.failed" -> { whole = m["response"].obj(); ended = true }
        }
    }

    private fun chat(m: Map<String, Any?>) {
        (m["usage"] as? Map<*, *>)?.let { count(it) }
        val choice = (m["choices"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return
        when (val content = (choice["delta"] as? Map<*, *>)?.get("content")) {
            is String -> out.append(content)
            is List<*> -> content.list().map { it.obj() }.filter { it.str("type") == "text" }.forEach { out.append(it.str("text").orEmpty()) }
            else -> {}
        }
        (choice["finish_reason"] as? String)?.takeIf { it.isNotEmpty() }?.let { stop = it; ended = true }
    }

    /** Les comptes sont cumulés par les services : le dernier reçu l'emporte. */
    private fun count(m: Map<*, *>) { for ((k, v) in m) if (k is String) usage[k] = v }

    companion object {
        /** La demande [body], à faire répondre au fil de l'eau. Gemini ne donne ses jetons que si on les demande. */
        fun request(provider: AiProvider, body: String): String {
            require(body.endsWith("}") && body.length > 2)
            return body.dropLast(1) + ",\"stream\":true" +
                (if (provider === AiProviders.GEMINI) ",\"stream_options\":{\"include_usage\":true}" else "") + "}"
        }
    }
}
