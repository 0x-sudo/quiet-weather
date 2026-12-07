package dev.quietweather.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import dev.quietweather.R
import dev.quietweather.data.AstroCalc
import dev.quietweather.model.AqiScale
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.Fmt
import dev.quietweather.model.WeatherBundle
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale

@Composable
internal fun AirContents(bundle: WeatherBundle, side: Dp) {
    val context = LocalContext.current
    val reading = aqi(bundle)
    if (reading == null) {
        WidgetText(context.getString(R.string.widget_no_value), 19, GlanceModifier.semantics {
            contentDescription = context.getString(R.string.widget_air_unavailable)
        }, compact = true)
        return
    }
    val category = if (reading.european) AqiScale.eu(reading.value) else AqiScale.us(reading.value)
    val labels = if (reading.european) euAqiLabels else usAqiLabels
    val number = NumberFormat.getIntegerInstance().format(reading.value)
    val tone = lerp(Color(AqiScale.colorArgb(category)), LocalWidgetInk.current.getColor(context), 0.26f)
    val dial = side * 0.76f
    Box(GlanceModifier.size(dial), contentAlignment = Alignment.Center) {
        Ring(dial, ColorProvider(tone))
        WidgetText(number, (side.value * 0.40f).toInt(), GlanceModifier.semantics {
            contentDescription = context.getString(R.string.widget_aqi_reading, number, context.getString(labels[category.ordinal]))
        }, bold = true, fit = dial - 10.dp, compact = true)
    }
}

@Composable
internal fun SunContents(weather: WidgetWeather, bundle: WeatherBundle, size: DpSize) {
    val today = weather.today(bundle)
    val progress = AstroCalc.sunProgress(today?.sunrise, today?.sunset, weather.now)
    val night = progress == null && ((today?.sunrise != null && today.sunset != null) || !bundle.current.isDay)
    val width = size.width - 24.dp
    val gap = 6.dp
    val eventWidth = (width - gap) / 2
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SunArc(minOf(width * 0.66f, 64.dp), size.height * 0.49f, progress, night)
        Spacer(GlanceModifier.height(2.dp))
        Row(GlanceModifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
            SunTime(weather, bundle, today?.sunrise, R.string.widget_sunrise, eventWidth, Alignment.Start)
            Spacer(GlanceModifier.width(gap))
            SunTime(weather, bundle, today?.sunset, R.string.widget_sunset, eventWidth, Alignment.End)
        }
    }
}

@Composable
private fun SunTime(weather: WidgetWeather, bundle: WeatherBundle, time: Long?, label: Int, width: Dp, align: Alignment.Horizontal) {
    val context = LocalContext.current
    val text = time?.let { Fmt.time(it, bundle.zone, weather.units, weather.systemIs24) }
        ?: context.getString(R.string.widget_no_value)
    Column(GlanceModifier.width(width), horizontalAlignment = align) {
        WidgetText(text, 11, GlanceModifier.semantics {
            contentDescription = context.getString(R.string.widget_metric_reading, context.getString(label), text)
        }, bold = true, fit = width - 1.dp, compact = true)
    }
}

internal fun WidgetWeather.today(bundle: WeatherBundle): DailyPoint? {
    val date = Instant.ofEpochMilli(now).atZone(bundle.zone).toLocalDate().toEpochDay()
    return bundle.daily.firstOrNull { it.epochDay == date }
}

internal data class AqiReading(val value: Int, val european: Boolean)

internal fun aqi(bundle: WeatherBundle): AqiReading? {
    val air = bundle.air ?: return null
    val country = bundle.place.countryCode?.uppercase(Locale.ROOT)
    val europe = bundle.zone.id.startsWith("Europe/") || country in europeanCountries
    return when {
        (europe || air.usAqi == null) && air.europeanAqi != null -> AqiReading(air.europeanAqi, european = true)
        air.usAqi != null -> AqiReading(air.usAqi, european = false)
        else -> null
    }
}

private val europeanCountries = setOf("AL", "AD", "AT", "BA", "BE", "BG", "BY", "CH", "CY", "CZ", "DE", "DK",
    "EE", "ES", "FI", "FO", "FR", "GB", "GG", "GI", "GR", "HR", "HU", "IE", "IM", "IS", "IT", "JE", "LI",
    "LT", "LU", "LV", "MC", "MD", "ME", "MK", "MT", "NL", "NO", "PL", "PT", "RO", "RS", "RU", "SE", "SI",
    "SK", "SM", "TR", "UA", "VA", "XK")

private val usAqiLabels = intArrayOf(
    R.string.widget_aqi_good, R.string.widget_aqi_moderate, R.string.widget_aqi_sensitive,
    R.string.widget_aqi_unhealthy, R.string.widget_aqi_very_unhealthy, R.string.widget_aqi_hazardous,
)
private val euAqiLabels = intArrayOf(
    R.string.widget_aqi_good, R.string.widget_aqi_fair, R.string.widget_aqi_moderate,
    R.string.widget_aqi_poor, R.string.widget_aqi_very_poor, R.string.widget_aqi_extremely_poor,
)
