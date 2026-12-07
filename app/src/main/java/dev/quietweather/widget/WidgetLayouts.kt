package dev.quietweather.widget

import android.graphics.Paint
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import dev.quietweather.R
import dev.quietweather.model.Condition
import dev.quietweather.model.Fmt
import dev.quietweather.model.WeatherBundle
import dev.quietweather.ui.components.conditionIcon
import dev.quietweather.ui.components.conditionIconAccent
import dev.quietweather.ui.components.conditionLabel
import java.util.Calendar
import java.util.TimeZone

@Composable
internal fun WidgetContents(kind: WidgetKind, weather: WidgetWeather, size: DpSize) {
    val bundle = weather.bundle
    when {
        kind == WidgetKind.CLOCK -> ClockContents(weather, bundle, size)
        bundle == null -> WidgetText(LocalContext.current.getString(R.string.widget_open_app), 10,
            lines = 2, align = TextAlign.Center, fit = size.width - 14.dp, compact = true)
        else -> when (kind) {
            WidgetKind.NOW, WidgetKind.NOW_SQUARE -> NowContents(weather, bundle, size, kind == WidgetKind.NOW_SQUARE)
            WidgetKind.HOURLY -> HourlyContents(weather, bundle, size)
            WidgetKind.SUN -> SunContents(weather, bundle, size)
            WidgetKind.AIR -> AirContents(bundle, size.width)
            WidgetKind.CLOCK -> Unit
        }
    }
}

@Composable
private fun NowContents(weather: WidgetWeather, bundle: WeatherBundle, size: DpSize, square: Boolean) {
    val current = bundle.current
    val temp = if (current.temperatureC.isFinite()) Fmt.temp(current.temperatureC, weather.units)
        else LocalContext.current.getString(R.string.chart_missing_value)
    val colors = GlanceTheme.colors
    val transparent = weather.config.background == WidgetBackground.TRANSPARENT
    val label = LocalContext.current.getString(conditionLabel(current.condition))
    val tiny = !square && size.width < nowPillMinWidth
    val blob = when {
        square -> minOf(size.height * 0.30f, 34.dp)
        tiny -> minOf(size.height * 0.40f, 23.dp)
        else -> minOf(size.height * 0.64f, 32.dp)
    }
    val icon: @Composable () -> Unit = {
        Box(GlanceModifier.size(blob), contentAlignment = Alignment.Center) {
            if (!transparent) ShapeMask(MaterialShapes.Clover4Leaf, blob, blob, colors.secondaryContainer)
            WeatherIcon(current.condition, current.isDay, blob * if (tiny) 0.77f else 0.68f,
                label,
                if (transparent) LocalWidgetInk.current else colors.onSecondaryContainer)
        }
    }
    if (square || tiny) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            icon()
            Spacer(GlanceModifier.height(if (square) 4.dp else 2.dp))
            val fontSize = (size.height.value * 0.37f).toInt()
            WidgetText(temp, fontSize, bold = true, fit = size.width - 14.dp, compact = true)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(GlanceModifier.width(8.dp))
            WidgetText(temp, (size.height.value * 0.55f).toInt(), bold = true,
                fit = size.width - blob - 28.dp, compact = true)
        }
    }
}

@Composable
private fun ClockContents(weather: WidgetWeather, bundle: WeatherBundle?, size: DpSize) {
    val width = size.width - 32.dp
    val clockWidth = if (bundle == null) width else width * 0.55f
    val weatherWidth = width - clockWidth
    val clockHeight = size.height - 8.dp
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    val timezone = bundle?.timezone
    val clock24 = weather.units.clock24
    val ink = LocalWidgetInk.current.getColor(context)
    val clock = remember(clockWidth, clockHeight, locale, timezone, weather.now, clock24, weather.systemIs24, ink) {
        val format12 = DateFormat.getBestDateTimePattern(locale, "hma")
        val format24 = DateFormat.getBestDateTimePattern(locale, "Hm")
        val dateFormat = DateFormat.getBestDateTimePattern(locale, "EEEMMMd")
        val calendar = Calendar.getInstance(timezone?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault(), locale)
        val paint = Paint().apply { textSize = 100f }
        val dateRatio = (paint.measureText(DateFormat.format(dateFormat, calendar).toString()) / 100f).coerceAtLeast(1f)
        val dateSize = minOf(clockHeight.value * 0.25f, (clockWidth.value - 6f) / dateRatio)
        val timeFormat = if (clock24 ?: weather.systemIs24) format24 else format12
        paint.typeface = Typeface.DEFAULT_BOLD
        calendar.set(Calendar.MINUTE, 58)
        val timeRatio = listOf(10, 22).maxOf { hour ->
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            paint.measureText(DateFormat.format(timeFormat, calendar).toString()) / 100f
        }.coerceAtLeast(1f)
        val timeSize = minOf(clockHeight.value * 0.60f, (clockWidth.value - 6f) / timeRatio)
        RemoteViews(context.packageName, R.layout.widget_clock_face).apply {
            setCharSequence(R.id.widget_clock_time, "setFormat12Hour", if (clock24 == true) format24 else format12)
            setCharSequence(R.id.widget_clock_time, "setFormat24Hour", if (clock24 == false) format12 else format24)
            setCharSequence(R.id.widget_clock_date, "setFormat12Hour", dateFormat)
            setCharSequence(R.id.widget_clock_date, "setFormat24Hour", dateFormat)
            if (timezone != null) {
                setString(R.id.widget_clock_time, "setTimeZone", timezone)
                setString(R.id.widget_clock_date, "setTimeZone", timezone)
            }
            setTextColor(R.id.widget_clock_time, ink.toArgb())
            setTextColor(R.id.widget_clock_date, ink.copy(alpha = 0.82f).toArgb())
            setTextViewTextSize(R.id.widget_clock_time, TypedValue.COMPLEX_UNIT_DIP, timeSize)
            setTextViewTextSize(R.id.widget_clock_date, TypedValue.COMPLEX_UNIT_DIP, dateSize)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AndroidRemoteViews(clock, GlanceModifier.width(clockWidth).height(clockHeight))
        if (bundle != null) {
            val current = bundle.current
            val iconSize = minOf(clockHeight * 0.64f, 29.dp)
            Spacer(GlanceModifier.width(1.dp).height(22.dp).background(ColorProvider(ink.copy(alpha = 0.24f))))
            Row(GlanceModifier.width(weatherWidth), horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically) {
                WeatherIcon(current.condition, current.isDay, iconSize, context.getString(conditionLabel(current.condition)))
                Spacer(GlanceModifier.width(6.dp))
                WidgetText(Fmt.temp(current.temperatureC, weather.units), (clockHeight.value * 0.59f).toInt(),
                    bold = true, fit = weatherWidth - iconSize - 16.dp, compact = true)
            }
        }
    }
}

@Composable
private fun HourlyContents(weather: WidgetWeather, bundle: WeatherBundle, size: DpSize) {
    val context = LocalContext.current
    val hours = remember(bundle, weather.now) { weather.nextHours(bundle) }
    if (hours.isEmpty()) {
        WidgetText(context.getString(R.string.widget_forecast_unavailable), 11, compact = true)
        return
    }
    val width = size.width - 22.dp
    val iconSize = minOf(size.height * 0.40f, 21.dp)
    Row(GlanceModifier.width(width), verticalAlignment = Alignment.CenterVertically) {
        for (hour in hours) {
            val temp = Fmt.temp(hour.temperatureC, weather.units)
            val time = Fmt.hour(hour.time, bundle.zone, weather.units, weather.systemIs24)
            val condition = context.getString(conditionLabel(hour.condition))
            Column(
                GlanceModifier.defaultWeight().padding(horizontal = 2.dp).semantics {
                    contentDescription = context.getString(R.string.widget_hourly_reading, time, condition, temp)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                WeatherIcon(hour.condition, hour.isDay, iconSize)
                Spacer(GlanceModifier.height(2.dp))
                WidgetText(temp, (size.height.value * 0.31f).toInt(), bold = true,
                    fit = width / hours.size - 8.dp, compact = true)
            }
        }
    }
}

internal fun WidgetWeather.nextHours(bundle: WeatherBundle) =
    bundle.hourlyFromNow(6, now).filter { it.time > now }.take(5)

@Composable
private fun WeatherIcon(
    condition: Condition, isDay: Boolean, size: Dp, label: String? = null, tint: ColorProvider = LocalWidgetInk.current,
) {
    val modifier = GlanceModifier.size(size)
    val context = LocalContext.current
    Box(modifier, contentAlignment = Alignment.Center) {
        conditionIconAccent(condition, isDay)?.let {
            val accent = ColorProvider(tint.getColor(context).copy(alpha = 0.58f))
            Image(ImageProvider(it), null, modifier, colorFilter = ColorFilter.tint(accent))
        }
        Image(ImageProvider(conditionIcon(condition, isDay)), label, modifier, colorFilter = ColorFilter.tint(tint))
    }
}
