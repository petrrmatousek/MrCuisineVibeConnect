package app.toque.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import app.toque.core.robot.Feature
import app.toque.core.robot.RobotProfiles
import java.io.InputStream
import java.util.concurrent.Executors

/**
 * Les photos des programmes du Smart, lues dans l'appli d'origine installée sur le robot. Toque n'en contient aucune :
 * elles appartiennent à Lidl. Appli absente, autre version ou photo illisible : le dessin de Toque reste.
 *
 * Les programmes propres à Toque ont leur photo dans assets/programs, libre et détourée : « réchauffer »
 * https://www.rawpixel.com/image/5970628/pumpkin-soup (CC0), « épaissir »
 * https://www.pexels.com/photo/top-view-of-bowls-with-different-sauces-5899670/ (licence Pexels).
 */
internal object StockPictures {
    private val NAMES = mapOf(
        Feature.KNEAD to "kneading", Feature.STEAM to "steaming", Feature.TOAST to "roasting",
        Feature.CLEANING to "cleaning", Feature.MIXER to "puree", Feature.SMOOTHIE to "smoothie",
        Feature.EGGS to "cooking_eggs", Feature.SOUS_VIDE to "sous_vide", Feature.SLOW_COOK to "slow_cook",
        Feature.FERMENT to "fermentation", Feature.RICE to "rice_cooking", Feature.KETTLE to "kettle",
        Feature.SLICER to "food_processor",
    )
    private val OWN = mapOf(Feature.REHEAT to "reheat", Feature.THICKEN to "thicken")

    /** Photo [name] de l'appli d'origine, ou null ; remplacée par les essais. Appelée hors du fil principal. */
    internal var source: (Context, String) -> InputStream? = ::fromStockApp

    /** Photos déjà lues, null : il n'y en a pas. Fil principal seulement. */
    private val cache = HashMap<String, Bitmap?>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "photos-programmes").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    internal fun forget() = cache.clear()

    private fun fromStockApp(c: Context, name: String): InputStream? {
        val pkg = RobotProfiles.active.vendorPackage
        val res = c.packageManager.getResourcesForApplication(pkg)
        val id = res.getIdentifier("lib_res_png_manual_home_$name", "drawable", pkg)
        return if (id == 0) null else res.openRawResource(id)
    }

    /**
     * La photo du programme [feature], affichée sur [sizePx] pixels de côté ; [drawing] quand il n'y en a pas. Lue une
     * seule fois, hors du fil principal : la vue rendue est vide jusque-là.
     */
    fun view(c: Context, feature: Feature, sizePx: Int, drawing: () -> View): View {
        val own = OWN[feature]
        val name = own ?: NAMES[feature] ?: return drawing()
        val box = FrameLayout(c)
        val key = "${if (own != null) "toque" else RobotProfiles.active.vendorPackage}/$name/$sizePx"
        fun fill(b: Bitmap?) {
            if (b == null) box.addView(drawing(), Ui.flp(Ui.WRAP, Ui.WRAP, android.view.Gravity.CENTER))
            else box.addView(ImageView(c).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }, Ui.flp())
        }
        if (key in cache) fill(cache[key])
        else {
            val app = c.applicationContext
            val read: (Context, String) -> InputStream? = if (own != null) { a, n -> a.assets.open("programs/$n.webp") } else source
            worker.execute {
                val b = try { decode(app, name, sizePx, read) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
                main.post { cache[key] = b; fill(b) }
            }
        }
        return box
    }

    /** Réduite à la lecture par une puissance de deux, jamais sous la taille affichée. */
    private fun decode(c: Context, name: String, sizePx: Int, read: (Context, String) -> InputStream?): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
        (read(c, name) ?: return null).use { BitmapFactory.decodeStream(it, null, o) }
        val side = minOf(o.outWidth, o.outHeight)
        if (side !in 1..4000) return null
        o.inJustDecodeBounds = false
        o.inSampleSize = 1
        while (side / (o.inSampleSize * 2) >= sizePx) o.inSampleSize *= 2
        return read(c, name)?.use { BitmapFactory.decodeStream(it, null, o) }
    }
}
