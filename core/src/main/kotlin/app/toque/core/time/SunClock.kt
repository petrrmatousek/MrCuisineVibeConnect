package app.toque.core.time

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Jour ou nuit dehors, calculé sur le robot : la position du soleil se déduit de l'heure et du lieu, et le lieu
 * est la ville du fuseau horaire (« Europe/Prague »). Rien n'est demandé à Internet. À l'autre bout d'un grand
 * pays l'écart atteint une demi-heure : assez juste pour éclaircir ou assombrir un écran.
 */
object SunClock {
    /** Heures du jour quand le lieu du fuseau n'est pas connu. */
    const val DAY_FROM = 7
    const val DAY_TO = 20

    /** Lever et coucher, en ms ; null quand le lieu est inconnu ou que le soleil ne franchit pas l'horizon ce jour-là. */
    class Day(val riseMs: Long, val setMs: Long)

    private class Place(val lat: Double, val lon: Double)

    /** Hauteur du centre du soleil quand son bord touche l'horizon, réfraction comprise. */
    private const val HORIZON = -0.833
    private const val J2000_MS = 946_728_000_000L
    private const val DAY_MS = 86_400_000.0

    fun knows(zone: String): Boolean = zone in places

    /** Fait-il nuit à [ms] dans [zone] ? */
    fun dark(ms: Long, zone: TimeZone): Boolean {
        val place = places[zone.id]
        if (place != null) return height(ms, place) < HORIZON
        val hour = Calendar.getInstance(zone).apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)
        return hour < DAY_FROM || hour >= DAY_TO
    }

    /** Le lever et le coucher du jour où tombe [ms] dans [zone], à la minute. */
    fun day(ms: Long, zone: TimeZone): Day? {
        val place = places[zone.id] ?: return null
        val start = Calendar.getInstance(zone).apply {
            timeInMillis = ms
            for (f in listOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) set(f, 0)
        }.timeInMillis
        var rise = 0L
        var set = 0L
        var up = height(start, place) >= HORIZON
        for (m in 1..24 * 60) {
            val t = start + m * 60_000L
            val now = height(t, place) >= HORIZON
            if (now && !up && rise == 0L) rise = t
            if (!now && up) set = t
            up = now
        }
        return if (rise > 0 && set > 0) Day(rise, set) else null
    }

    /** Hauteur du soleil au-dessus de l'horizon, en degrés (formules courtes de l'Astronomical Almanac, au centième de degré). */
    private fun height(ms: Long, place: Place): Double {
        val d = (ms - J2000_MS) / DAY_MS
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val l = Math.toRadians(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val rightAscension = atan2(cos(e) * sin(l), cos(l))
        val declination = asin(sin(e) * sin(l))
        val hourAngle = Math.toRadians((280.46061837 + 360.98564736629 * d + place.lon) % 360.0) - rightAscension
        val lat = Math.toRadians(place.lat)
        return Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
    }

    /** La ville de chaque fuseau : ceux que Toque propose ([ZoneLookup.COMMON]) et le reste de l'Europe. */
    private val places: Map<String, Place> = mapOf(
        "Europe/Paris" to Place(48.86, 2.35), "Europe/Brussels" to Place(50.85, 4.35), "Europe/Luxembourg" to Place(49.61, 6.13),
        "Europe/Zurich" to Place(47.37, 8.54), "Europe/Monaco" to Place(43.73, 7.42), "Europe/Berlin" to Place(52.52, 13.40),
        "Europe/Vienna" to Place(48.21, 16.37), "Europe/Amsterdam" to Place(52.37, 4.90), "Europe/Madrid" to Place(40.42, -3.70),
        "Europe/Lisbon" to Place(38.72, -9.14), "Europe/Rome" to Place(41.90, 12.50), "Europe/London" to Place(51.51, -0.13),
        "Europe/Dublin" to Place(53.35, -6.26), "Europe/Warsaw" to Place(52.23, 21.01), "Europe/Prague" to Place(50.09, 14.42),
        "Europe/Bratislava" to Place(48.15, 17.11), "Europe/Budapest" to Place(47.50, 19.04), "Europe/Bucharest" to Place(44.43, 26.10),
        "Europe/Athens" to Place(37.98, 23.73), "Europe/Helsinki" to Place(60.17, 24.94), "Europe/Stockholm" to Place(59.33, 18.07),
        "Europe/Copenhagen" to Place(55.68, 12.57), "Europe/Oslo" to Place(59.91, 10.75), "Europe/Tallinn" to Place(59.44, 24.75),
        "Europe/Riga" to Place(56.95, 24.11), "Europe/Vilnius" to Place(54.69, 25.28), "Europe/Kiev" to Place(50.45, 30.52),
        "Europe/Kyiv" to Place(50.45, 30.52), "Europe/Chisinau" to Place(47.01, 28.86), "Europe/Sofia" to Place(42.70, 23.32),
        "Europe/Zagreb" to Place(45.81, 15.98), "Europe/Ljubljana" to Place(46.05, 14.51), "Europe/Belgrade" to Place(44.79, 20.45),
        "Europe/Sarajevo" to Place(43.86, 18.41), "Europe/Skopje" to Place(41.99, 21.43), "Europe/Podgorica" to Place(42.43, 19.26),
        "Europe/Tirane" to Place(41.33, 19.82), "Europe/Malta" to Place(35.90, 14.51), "Europe/Andorra" to Place(42.51, 1.52),
        "Europe/Vaduz" to Place(47.14, 9.52), "Europe/Istanbul" to Place(41.01, 28.98), "Asia/Nicosia" to Place(35.19, 33.38),
        "Atlantic/Canary" to Place(28.12, -15.43), "Atlantic/Madeira" to Place(32.65, -16.91), "Atlantic/Azores" to Place(37.74, -25.67),
        "Africa/Casablanca" to Place(33.57, -7.59), "Africa/Algiers" to Place(36.75, 3.06), "Africa/Tunis" to Place(36.81, 10.18),
        "Africa/Dakar" to Place(14.72, -17.47), "Indian/Reunion" to Place(-20.88, 55.45), "Indian/Mayotte" to Place(-12.78, 45.23),
        "Indian/Mauritius" to Place(-20.16, 57.50), "America/Guadeloupe" to Place(16.24, -61.53), "America/Martinique" to Place(14.61, -61.08),
        "America/Cayenne" to Place(4.92, -52.33), "America/Miquelon" to Place(46.78, -56.18), "America/Montreal" to Place(45.50, -73.57),
        "America/Toronto" to Place(43.65, -79.38), "Pacific/Noumea" to Place(-22.27, 166.44), "Pacific/Tahiti" to Place(-17.54, -149.57),
    )
}
