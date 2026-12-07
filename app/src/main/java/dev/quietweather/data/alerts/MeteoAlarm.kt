package dev.quietweather.data.alerts

import android.util.Xml
import dev.quietweather.model.Place
import dev.quietweather.model.WeatherAlert
import java.io.InputStream
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.xmlpull.v1.XmlPullParser

private const val HOST = "https://feeds.meteoalarm.org"
private const val ATOM = "http://www.w3.org/2005/Atom"
private const val CAP = "urn:oasis:names:tc:emergency:cap:1.2"
private const val XML = "http://www.w3.org/XML/1998/namespace"
private const val SOURCE = "MeteoAlarm"

// Country names in the public legacy Atom feed index.
private val feeds = mapOf(
    "AD" to "andorra", "AT" to "austria", "BE" to "belgium", "BA" to "bosnia-herzegovina",
    "BG" to "bulgaria", "HR" to "croatia", "CY" to "cyprus", "CZ" to "czechia",
    "DK" to "denmark", "EE" to "estonia", "FI" to "finland", "FR" to "france",
    "DE" to "germany", "GR" to "greece", "HU" to "hungary", "IS" to "iceland",
    "IE" to "ireland", "IT" to "italy", "LV" to "latvia", "LT" to "lithuania",
    "LU" to "luxembourg", "MT" to "malta", "MD" to "moldova", "ME" to "montenegro",
    "NL" to "netherlands", "MK" to "republic-of-north-macedonia", "NO" to "norway",
    "PL" to "poland", "PT" to "portugal", "RO" to "romania", "RS" to "serbia",
    "SK" to "slovakia", "SI" to "slovenia", "ES" to "spain", "SE" to "sweden",
    "CH" to "switzerland", "UA" to "ukraine", "GB" to "united-kingdom", "UK" to "united-kingdom",
)

internal suspend fun fetchMeteoAlarm(place: Place, code: String?, now: Long): List<WeatherAlert> {
    val slug = feeds[code ?: countryCode(place.country)] ?: return emptyList()
    val matcher = AreaMatcher(place)
    val languages = Locale.getDefault()
    val started = System.nanoTime()
    // These endpoints return XML but reject a MIME-specific Accept header.
    val entries = alertRequest("$HOST/feeds/meteoalarm-legacy-atom-$slug", "*/*") {
        readAtom(it, matcher, slug, now)
    }
    val groups = entries.groupBy { it.capUrl ?: it.alert.id }.values
    val detailBudget = minOf(1_800L, 7_650L - (System.nanoTime() - started) / 1_000_000)
    return coroutineScope {
        groups.map { group ->
            async {
                val matches = group.filter(AtomEntry::matches)
                val fallback = matches.minByOrNull { rank(it.language, languages) }?.alert
                val url = group.first().capUrl
                if (url == null || detailBudget <= 0) return@async listOfNotNull(fallback)
                val codes = matches.flatMap { it.codes }.toSet()
                withTimeoutOrNull(detailBudget) {
                    runCatching {
                        alertRequest(url, "*/*", timeoutMs = detailBudget.toInt()) {
                            listOfNotNull(readCap(it, matcher, codes, fallback, url, languages, now))
                        }
                    }.getOrElse { listOfNotNull(fallback) }
                } ?: listOfNotNull(fallback)
            }
        }.awaitAll().flatten()
    }
}

private fun countryCode(name: String?): String? {
    if (name.isNullOrBlank()) return null
    return feeds.keys.firstOrNull { code ->
        val country = Locale.Builder().setRegion(code).build()
        name.equals(country.getDisplayCountry(Locale.ENGLISH), ignoreCase = true) ||
            name.equals(country.getDisplayCountry(Locale.getDefault()), ignoreCase = true)
    }
}

private data class AtomEntry(
    val capUrl: String?,
    val alert: WeatherAlert,
    val matches: Boolean,
    val codes: List<String>,
    val language: String?,
)

private fun readAtom(input: InputStream, matcher: AreaMatcher, slug: String, now: Long): List<AtomEntry> {
    val parser = parser(input)
    parser.require(XmlPullParser.START_TAG, ATOM, "feed")
    val capLink = Regex("${Regex.escape(HOST)}/api/v1/warnings/feeds-$slug/[a-zA-Z0-9-]+")
    return buildList {
        parser.children entry@ {
            if (namespace != ATOM || name != "entry") return@entry
            val tags = mutableMapOf<String, String>()
            val area = AlertArea()
            val inheritedLanguage = getAttributeValue(XML, "lang")
            var capUrl: String? = null
            var areaUrl: String? = null
            children {
                when {
                    namespace == ATOM && name == "link" -> {
                        val href = getAttributeValue(null, "href")
                        val type = getAttributeValue(null, "type")
                        if (type == "application/cap+xml" && href != null && capLink.matches(href)) capUrl = href
                        if (href?.startsWith("https://meteoalarm.org?geocode=") == true ||
                            href?.startsWith("https://meteoalarm.org?polygon=") == true
                        ) areaUrl = href
                    }
                    namespace == ATOM && name in atomFields -> tags[name] = nextText().trim()
                    namespace == CAP && name in capFields -> tags[name] = nextText().trim()
                    namespace == CAP -> readAreaField(area, matcher)
                }
            }
            if (!isPublicWarning(tags["status"], tags["message_type"], tags["scope"])) return@entry
            val expires = alertTime(tags["expires"])
            if (expires != null && expires <= now) return@entry
            val matched = area.matches(matcher)
            // shortcut: Named, geocoded Atom entries screen CAP downloads; use a public point lookup if available.
            if (!matched && (area.codes.isNotEmpty() || area.hasGeometry || capUrl == null)) return@entry
            val id = tags["identifier"] ?: capUrl ?: tags["id"] ?: return@entry
            val event = tags["event"]?.ifBlank { null } ?: tags["title"]?.ifBlank { null } ?: return@entry
            add(AtomEntry(
                capUrl = capUrl,
                alert = WeatherAlert(
                    id = id,
                    event = event,
                    headline = tags["title"]?.ifBlank { null } ?: event,
                    description = "",
                    instruction = null,
                    severity = alertSeverity(tags["severity"]),
                    onset = alertTime(tags["onset"]) ?: alertTime(tags["effective"]),
                    expires = expires,
                    senderName = null,
                    source = SOURCE,
                    url = areaUrl ?: capUrl,
                ),
                matches = matched,
                codes = area.codes,
                language = tags["language"] ?: inheritedLanguage,
            ))
        }
    }
}

private fun readCap(
    input: InputStream,
    matcher: AreaMatcher,
    codes: Set<String>,
    fallback: WeatherAlert?,
    url: String,
    locale: Locale,
    now: Long,
): WeatherAlert? {
    val parser = parser(input)
    parser.require(XmlPullParser.START_TAG, CAP, "alert")
    val envelope = mutableMapOf<String, String>()
    var best: Map<String, String>? = null
    parser.children alert@ {
        if (namespace != CAP) return@alert
        if (name != "info") {
            if (name in envelopeFields) envelope[name] = nextText().trim()
            return@alert
        }
        val info = mutableMapOf<String, String>()
        var affected = false
        var hasArea = false
        children infoTag@ {
            if (namespace != CAP) return@infoTag
            if (name == "area") {
                hasArea = true
                val area = AlertArea()
                children { if (namespace == CAP) readAreaField(area, matcher) }
                affected = affected || area.matches(matcher, codes)
            } else if (name in capFields) {
                nextText().trim().takeIf(String::isNotEmpty)?.let { info[name] = it }
            }
        }
        if (!affected && (hasArea || fallback == null)) return@alert
        if (alertTime(info["expires"])?.let { it <= now } == true) return@alert
        val previous = best
        if (previous == null || rank(info["language"] ?: "en", locale) < rank(previous["language"] ?: "en", locale)) {
            best = info
        }
    }
    if (!isPublicWarning(envelope["status"], envelope["msgType"], envelope["scope"])) return null
    val info = best ?: return null
    val event = info["event"] ?: fallback?.event ?: return null
    return WeatherAlert(
        id = envelope["identifier"] ?: fallback?.id ?: url,
        event = event,
        headline = info["headline"] ?: fallback?.headline ?: event,
        description = info["description"].orEmpty(),
        instruction = info["instruction"],
        severity = info["severity"]?.let(::alertSeverity) ?: fallback?.severity ?: alertSeverity(null),
        onset = alertTime(info["onset"]) ?: alertTime(info["effective"]) ?: fallback?.onset,
        expires = alertTime(info["expires"]) ?: fallback?.expires,
        senderName = info["senderName"],
        source = SOURCE,
        url = fallback?.url ?: url,
    )
}

private val atomFields = setOf("id", "title")
private val capFields = setOf(
    "identifier", "language", "event", "headline", "description", "instruction", "severity", "onset",
    "effective", "expires", "senderName", "scope", "status", "message_type",
)
private val envelopeFields = setOf("identifier", "status", "msgType", "scope")

private fun isPublicWarning(status: String?, type: String?, scope: String?): Boolean =
    status == "Actual" && (type == "Alert" || type == "Update") && (scope == null || scope == "Public")

private fun rank(language: String?, locale: Locale): Int {
    val tag = language?.replace('_', '-') ?: return 3
    return when {
        tag.equals(locale.toLanguageTag(), ignoreCase = true) -> 0
        tag.substringBefore('-').equals(locale.language, ignoreCase = true) -> 1
        tag.substringBefore('-').equals("en", ignoreCase = true) -> 2
        else -> 3
    }
}

private fun parser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    if (getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
        setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    }
    setInput(input, null)
    nextTag()
}

private inline fun XmlPullParser.children(consume: XmlPullParser.() -> Unit) {
    val parentDepth = depth
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == parentDepth) return
        if (eventType == XmlPullParser.START_TAG && depth == parentDepth + 1) consume()
    }
    error("Incomplete alert feed")
}

private fun XmlPullParser.readAreaField(area: AlertArea, matcher: AreaMatcher) {
    when (name) {
        "areaDesc" -> area.name = nextText().trim()
        "geocode" -> children { if (name == "value") area.codes += nextText().trim() }
        "polygon" -> area.addGeometry(matcher.inPolygon(nextText()))
        "circle" -> area.addGeometry(matcher.inCircle(nextText()))
    }
}
