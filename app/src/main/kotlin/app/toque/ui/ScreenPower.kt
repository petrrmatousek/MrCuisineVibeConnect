package app.toque.ui

import android.content.Context
import android.os.PowerManager
import app.toque.core.machine.RootShell
import java.util.concurrent.Executors

/**
 * Écran entièrement éteint sur le Smart C1. Son rétroéclairage ne descend pas sous 16 % (`lcd_pwm_min_limit`) et rien
 * d'autre ne l'éteint que le sommeil d'Android : Toque endort donc Android comme la touche d'un téléphone, en gardant
 * le processeur éveillé (la base, les téléphones et la synchro de la nuit continuent).
 *
 * La molette réveille Android d'elle-même (son noyau envoie WAKEUP). L'écran tactile, lui, envoie encore ses touches
 * mais Android les ignore : un petit script en root attend le premier doigt et réveille Android à sa place.
 */
object ScreenPower {
    /** Lance une commande en root ; remplacée dans les essais. [timeoutMs] 0 : sans limite. */
    internal var root: (command: String, timeoutMs: Long) -> Boolean = { c, t -> RootShell.run(c, t).ok }

    private val exec = Executors.newSingleThreadExecutor()
    private var cpu: PowerManager.WakeLock? = null
    @Volatile private var wanted = false
    /** Un script attend déjà un doigt : resté d'une extinction finie à la molette, il sert encore. */
    @Volatile private var watching = false

    const val SLEEP = "input keyevent 223"

    /** Attend un doigt posé (BTN_TOUCH à 1) sur l'écran tactile, le seul des boutons du robot à avoir des axes. */
    const val WATCH_TOUCH = "for d in /sys/class/input/event*; do " +
        "[ \"\$(cat \$d/device/capabilities/abs)\" != 0 ] && e=/dev/input/\${d##*/}; done; [ -n \"\$e\" ] || exit 1; " +
        "exec 3< \$e || exit 1; while :; do " +
        "x=\$(dd bs=4096 count=1 <&3 2>/dev/null | od -A n -v -t x2 | tr -s ' \\n' ' '); [ -n \"\$x\" ] || exit 1; " +
        "case \"\$x\" in *\"0001 014a 0001\"*) break;; esac; done; input keyevent 224"

    fun off(c: Context) {
        wanted = true
        val power = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = cpu ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "toque:veille").apply { setReferenceCounted(false) }.also { cpu = it }
        lock.acquire()
        exec.execute {
            // Réveillé entre-temps : l'écran reste allumé.
            if (!wanted) return@execute
            if (!watching) {
                watching = true
                Thread({
                    try {
                        root(WATCH_TOUCH, 0)
                    } finally {
                        watching = false
                    }
                }, "toque-doigt").apply { isDaemon = true }.start()
            }
            root(SLEEP, 5_000)
        }
    }

    /** Rallume l'écran s'il est éteint (le verrou d'éveil se rend de lui-même) et laisse le processeur libre. */
    @Suppress("DEPRECATION")
    fun on(c: Context) {
        wanted = false
        val power = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isInteractive)
            power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "toque:reveil").acquire(2_000L)
        cpu?.let { if (it.isHeld) it.release() }
    }
}
