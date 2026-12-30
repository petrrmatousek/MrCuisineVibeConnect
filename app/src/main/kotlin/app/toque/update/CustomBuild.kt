package app.toque.update

import android.content.Context
import android.content.pm.PackageManager

/**
 * Version modifiée de Toque (gradlew -PtoqueCustom=true). Une version officielle l'écraserait avec ses ajouts :
 * Toque ne la propose pas de lui-même, et avertit avant de l'installer.
 */
object CustomBuild {
    /** Essais seulement : remplace la valeur du manifeste. */
    var forTests: Boolean? = null

    fun of(c: Context): Boolean = forTests ?: try {
        @Suppress("DEPRECATION")
        c.packageManager.getApplicationInfo(c.packageName, PackageManager.GET_META_DATA)
            .metaData?.getBoolean("app.toque.custom", false) == true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
