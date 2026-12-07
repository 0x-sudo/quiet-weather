package dev.quietweather.data.alerts

import dev.quietweather.model.Place
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class AlertArea {
    var name: String? = null
    val codes = mutableListOf<String>()
    var hasGeometry = false
        private set
    private var containsPoint = false

    fun addGeometry(containsPoint: Boolean?) {
        if (containsPoint == null) return
        hasGeometry = true
        this.containsPoint = this.containsPoint || containsPoint
    }

    fun matches(matcher: AreaMatcher, nearbyCodes: Set<String> = emptySet()): Boolean =
        if (hasGeometry) containsPoint
        else codes.any { it in nearbyCodes || matcher.isCode(it) } || matcher.isName(name)
}

internal class AreaMatcher(private val place: Place) {
    private val locality = place.name.normalized()
    private val region = place.region?.normalized().orEmpty()
    private val country = place.country?.normalized().orEmpty()

    fun isCode(code: String): Boolean = code.isNotBlank() &&
        place.region?.substringAfter(':')?.equals(code, ignoreCase = true) == true

    fun isName(name: String?): Boolean = name?.split(';')?.any { part ->
        val area = part.normalized()
        val plain = area.replace(adminPrefix, "")
        val city = area.replace(cityPrefix, "")
        area.isNotEmpty() && (
            area == locality || city == locality || area == region ||
                (plain.isNotEmpty() && plain == region.replace(adminPrefix, "")) ||
                (country.isNotEmpty() && area.removePrefix("all of ") == country)
            )
    } == true

    fun inPolygon(text: String): Boolean? {
        val vertices = text.trim().split(space).map { point(it) ?: return null }
        if (vertices.size < 3) return null
        val lat = place.latitude
        val lon = place.longitude
        var inside = false
        var previous = vertices.last()
        for (vertex in vertices) {
            val (y1, x1) = previous
            val (y2, x2) = vertex
            val cross = (lat - y1) * (x2 - x1) - (lon - x1) * (y2 - y1)
            if (abs(cross) < 1e-9 && lat in minOf(y1, y2)..maxOf(y1, y2) &&
                lon in minOf(x1, x2)..maxOf(x1, x2)
            ) return true
            if ((y1 > lat) != (y2 > lat) && lon < x1 + (x2 - x1) * (lat - y1) / (y2 - y1)) {
                inside = !inside
            }
            previous = vertex
        }
        return inside
    }

    fun inCircle(text: String): Boolean? {
        val fields = text.trim().split(space, limit = 2)
        if (fields.size != 2) return null
        val (latitude, longitude) = point(fields[0]) ?: return null
        val radius = fields[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val halfLat = sin((place.latitude - latitude) * PI / 360)
        val halfLon = sin((place.longitude - longitude) * PI / 360)
        val a = halfLat * halfLat +
            cos(latitude * PI / 180) * cos(place.latitude * PI / 180) * halfLon * halfLon
        return 12_742 * asin(sqrt(a.coerceIn(0.0, 1.0))) <= radius
    }
}

private val space = Regex("\\s+")
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")
private val cityPrefix = Regex("^(kreisfreie stadt|stadt|city of) ")
private val adminPrefix = Regex(
    "^(landkreis|kreis|region|county of|county|department of|departement de|province of|province) ",
)

private fun String.normalized(): String = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "").replace(separators, " ").trim()

private fun point(text: String): Pair<Double, Double>? {
    val lat = text.substringBefore(',').toDoubleOrNull() ?: return null
    val lon = text.substringAfter(',', "").toDoubleOrNull() ?: return null
    return if (lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
}
