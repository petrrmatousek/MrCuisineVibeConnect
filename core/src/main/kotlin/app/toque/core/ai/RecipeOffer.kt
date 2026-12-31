package app.toque.core.ai

import app.toque.core.companion.HttpHandler
import app.toque.core.companion.HttpLimits
import app.toque.core.companion.HttpRequest
import app.toque.core.companion.HttpResponse
import app.toque.core.json.Json

/** Les phrases de la page où l'on colle une recette, déjà traduites. */
class RecipePageTexts(
    val title: String, val intro: String, val field: String, val send: String, val sending: String,
    val done: String, val failed: String, val invalid: String, val expired: String,
)

/**
 * Une page servie au téléphone pour coller le lien ou le texte d'une recette plutôt que de le taper sur le robot. Comme
 * [AiKeyOffer] : une adresse au hasard ([id]), un seul envoi, une durée. Rien n'est chiffré : une recette n'est pas un
 * secret. Ce qui arrive n'est que du texte, borné, remis à [onText].
 */
class RecipeOffer(
    val id: String,
    private val texts: RecipePageTexts,
    private val until: Long,
    private val now: () -> Long,
    private val onText: (String) -> Unit,
) : HttpHandler {
    private var finished = false

    @get:Synchronized val closed: Boolean get() = finished || now() >= until

    @Synchronized fun close() { finished = true }

    fun url(address: String, port: Int): String = "http://$address:$port/r/$id"

    override fun maxBodyBytes(method: String, segments: List<String>, headers: Map<String, String>): Int = MAX_BODY

    override fun handle(request: HttpRequest): HttpResponse {
        if (request.segments != listOf("r", id)) return plain(404, "Not found")
        return when (request.method) {
            "GET" -> if (closed) page(410, expired()) else page(200, form())
            "POST" -> receive(request.bodyText)
            else -> plain(405, "Method not allowed")
        }
    }

    @Synchronized private fun receive(body: String): HttpResponse {
        if (closed) return answer(410, false)
        val text = clean(body)
        if (text.length < MIN_TEXT) return answer(400, false)
        finished = true
        onText(text)
        return answer(200, true)
    }

    private fun answer(status: Int, ok: Boolean) = HttpResponse(status, "application/json; charset=utf-8",
        Json.write(mapOf("ok" to ok)).toByteArray(Charsets.UTF_8), NO_STORE)
    private fun plain(status: Int, text: String) = HttpResponse(status, "text/plain; charset=utf-8", text.toByteArray(Charsets.UTF_8), NO_STORE)
    private fun page(status: Int, html: String) = HttpResponse(status, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8), NO_STORE)

    private fun expired() = PhonePage.head(texts.title) + "<h1>${PhonePage.html(texts.title)}</h1><p id=\"m\">${PhonePage.html(texts.expired)}</p></body></html>"

    private fun form(): String {
        fun h(s: String) = PhonePage.html(s)
        fun j(s: String) = PhonePage.js(s)
        return PhonePage.head(texts.title) + "<h1>${h(texts.title)}</h1><p>${h(texts.intro)}</p>" +
            "<textarea id=\"k\" maxlength=\"$MAX_CHARS\" placeholder=\"${h(texts.field)}\"></textarea>" +
            "<button id=\"b\">${h(texts.send)}</button><p id=\"m\"></p><script>(function(){" +
            "var T={sending:${j(texts.sending)},done:${j(texts.done)},failed:${j(texts.failed)},invalid:${j(texts.invalid)},expired:${j(texts.expired)}};" +
            SCRIPT + "})();</script></body></html>"
    }

    companion object {
        const val MIN_TEXT = 4
        const val MAX_CHARS = WebRecipe.MAX_TEXT
        /** Jusqu'à trois octets par lettre accentuée ou cyrillique. */
        const val MAX_BODY = 3 * MAX_CHARS
        const val VALID_MS = 10 * 60_000L

        fun limits() = HttpLimits(maxHeaderBytes = 4 * 1024, maxHeaderCount = 48, maxBodyBytes = MAX_BODY,
            maxConnections = 6, maxPerClient = 4, reservedForTrusted = 0, maxLongPollMs = 1_000, handlerDeadlineMs = 15_000)
        private val NO_STORE = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")

        /** Lien ou texte tel qu'il sera montré dans le champ du robot : sans caractère de commande, fins de ligne simples. */
        fun clean(text: String): String = text.replace("\r\n", "\n").filter { it == '\n' || !it.isISOControl() }.trim().take(MAX_CHARS)

        private const val SCRIPT = """
var k=document.getElementById("k"),b=document.getElementById("b"),m=document.getElementById("m");
function off(t){m.textContent=t;b.disabled=true;k.disabled=true;}
b.onclick=function(){
  var text=(k.value||"").replace(/^\s+|\s+$/g,"");
  if(text.length<4){m.textContent=T.invalid;return;}
  b.disabled=true;m.textContent=T.sending;
  var x=new XMLHttpRequest();
  x.open("POST",location.pathname,true);
  x.setRequestHeader("Content-Type","text/plain;charset=UTF-8");
  x.onreadystatechange=function(){
    if(x.readyState!==4)return;
    if(x.status===200){k.value="";off(T.done);}
    else if(x.status===410)off(T.expired);
    else{m.textContent=T.failed;b.disabled=false;}
  };
  x.send(text);
};
"""
    }
}
