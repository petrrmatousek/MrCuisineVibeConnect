package app.toque.ai

import android.os.Handler
import android.os.Looper
import app.toque.companion.LanAddress
import app.toque.core.ai.AiKeyTransfer
import app.toque.core.ai.RecipeOffer
import app.toque.core.ai.RecipePageTexts
import app.toque.core.companion.HttpServer
import app.toque.core.i18n.tr
import java.net.InetAddress
import java.security.SecureRandom

/**
 * Réception du lien ou du texte d'une recette collé sur un téléphone ([RecipeOffer]) : un petit serveur à part, sur un
 * port libre du Wi-Fi, ouvert seulement tant que l'écran est affiché. Il n'a accès ni à la machine ni aux recettes.
 */
internal class RecipeReceiver(private val onText: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var server: HttpServer? = null
    @Volatile private var offer: RecipeOffer? = null
    @Volatile private var stopped = false

    val open: Boolean get() = offer?.closed == false

    /** Rend à [ready] l'adresse à mettre dans le QR code (null : pas de Wi-Fi, ou port impossible à ouvrir). */
    fun start(ready: (String?) -> Unit) {
        Thread {
            val url = try { listen() } catch (_: Exception) { null }
            main.post { if (!stopped) ready(url) }
        }.apply { isDaemon = true }.start()
    }

    private fun listen(): String? {
        if (!enabled) return null
        val address = LanAddress.ipv4() ?: return null
        val id = AiKeyTransfer.encode(ByteArray(12).also { SecureRandom().nextBytes(it) })
        val texts = RecipePageTexts(
            title = tr("Recette pour le robot"),
            intro = tr("Collez le lien d'une page, ou le texte entier d'une recette."),
            field = tr("Lien ou texte de la recette"),
            send = tr("Envoyer au robot"),
            sending = tr("Envoi…"),
            done = tr("Envoyé. La suite est sur l'écran du robot."),
            failed = tr("L'envoi a échoué. Réessayez."),
            invalid = tr("Collez le lien d'une page, ou le texte entier d'une recette."),
            expired = tr("Ce code n'est plus valable. Affichez-en un nouveau sur le robot."),
        )
        val made = RecipeOffer(id, texts, System.currentTimeMillis() + RecipeOffer.VALID_MS, { System.currentTimeMillis() }) { text ->
            main.post { if (!stopped) onText(text) }
        }
        val http = HttpServer(made, 0, InetAddress.getByName(address), RecipeOffer.limits())
        synchronized(this) {
            if (stopped) return null
            http.start()
            server = http
            offer = made
        }
        return made.url(address, http.boundPort)
    }

    fun stop() {
        val http: HttpServer?
        synchronized(this) {
            stopped = true
            offer?.close()
            http = server
            server = null
        }
        if (http != null) Thread { runCatching { http.stop() } }.apply { isDaemon = true }.start()
    }

    companion object {
        /** Faux dans les essais d'écran : ils n'ouvrent aucun port sur la machine qui les exécute. */
        @Volatile internal var enabled = true
    }
}
