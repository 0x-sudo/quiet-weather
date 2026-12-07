package dev.quietweather.data.net

import dev.quietweather.model.AirQuality
import dev.quietweather.model.AlertSeverity
import dev.quietweather.model.AqiPoint
import dev.quietweather.model.Condition
import dev.quietweather.model.CurrentWeather
import dev.quietweather.model.DailyPoint
import dev.quietweather.model.HourlyPoint
import dev.quietweather.model.MinutelyPoint
import dev.quietweather.model.Place
import dev.quietweather.model.Pollen
import dev.quietweather.model.PollenType
import dev.quietweather.model.WeatherAlert
import dev.quietweather.model.WeatherBundle
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Private disk format. Counts are bounded before allocating; gzip also checks the snapshot CRC. */
internal object BundleSnapshot {
    private const val VERSION = 0x51570001 // QW, schema 1
    private const val MAX_TEXT = 16 * 1024 * 1024
    private const val MAX_BYTES = 32 * 1024 * 1024

    fun write(stream: FileOutputStream, b: WeatherBundle) {
        val gzip = object : GZIPOutputStream(stream, 8 * 1024) {
            init { def.setLevel(Deflater.BEST_SPEED) }
        }
        // Buffer above gzip: do not call the compressor once per scalar.
        DataOutputStream(gzip.buffered()).use { out ->
            with(out) {
                writeInt(VERSION)
                writePlace(b.place)
                writeLong(b.fetchedAt)
                text(b.timezone)
                writeInt(b.utcOffsetSeconds)
                text(b.model)
                writeCurrent(b.current)
                count(b.hourly.size, 1024)
                val extended = b.hourly.any { h ->
                    h.humidity != 0 || h.dewPointC.toBits() != h.temperatureC.toBits() || h.snowfallCm.toBits() != 0L ||
                        h.cloudCover != 0 || h.windKmh.toBits() != 0L || h.gustKmh.toBits() != 0L || h.windDirectionDeg != 0 ||
                        h.visibilityM != null || h.uvIndex != null || h.pressureHpa != 1013.25
                }
                writeBoolean(extended)
                for (h in b.hourly) with(h) {
                    writeLong(time)
                    writeDouble(temperatureC)
                    writeDouble(apparentC)
                    optional(precipitationProbability)
                    writeDouble(precipitationMm)
                    writeInt(weatherCode)
                    writeBoolean(isDay)
                    if (extended) {
                        writeInt(humidity)
                        writeDouble(dewPointC)
                        writeDouble(snowfallCm)
                        writeInt(cloudCover)
                        writeDouble(windKmh)
                        writeDouble(gustKmh)
                        writeInt(windDirectionDeg)
                        optional(visibilityM)
                        optional(uvIndex)
                        writeDouble(pressureHpa)
                    }
                }
                count(b.daily.size, 64)
                for (day in b.daily) writeDay(day)
                count(b.minutely15.size, 1024)
                for (point in b.minutely15) {
                    writeLong(point.time)
                    writeDouble(point.precipitationMm)
                }
                writeBoolean(b.air != null)
                b.air?.let { writeAir(it) }
                count(b.alerts.size, 16_384)
                for (alert in b.alerts) writeAlert(alert)
                if (size() > MAX_BYTES) throw IOException("Weather snapshot too large")
                flush()
                gzip.finish()
                stream.fd.sync()
            }
        }
    }

    private fun DataOutputStream.writePlace(place: Place) = with(place) {
        text(id)
        text(name)
        optional(region)
        optional(country)
        optional(countryCode)
        writeDouble(latitude)
        writeDouble(longitude)
        optional(timezone)
        writeBoolean(isCurrentLocation)
    }

    private fun DataOutputStream.writeCurrent(current: CurrentWeather) = with(current) {
        writeLong(time)
        writeDouble(temperatureC)
        writeDouble(apparentC)
        writeInt(humidity)
        writeDouble(dewPointC)
        writeBoolean(isDay)
        writeInt(weatherCode)
        writeDouble(precipitationMm)
        writeDouble(rainMm)
        writeDouble(showersMm)
        writeDouble(snowfallCm)
        writeInt(cloudCover)
        writeDouble(pressureHpa)
        writeDouble(surfacePressureHpa)
        writeDouble(windKmh)
        writeDouble(gustKmh)
        writeInt(windDirectionDeg)
        optional(visibilityM)
        optional(uvIndex)
    }

    private fun DataOutputStream.writeDay(day: DailyPoint) = with(day) {
        writeLong(epochDay)
        writeInt(weatherCode)
        writeDouble(maxC)
        writeDouble(minC)
        writeDouble(apparentMaxC)
        writeDouble(apparentMinC)
        optional(sunrise)
        optional(sunset)
        writeDouble(daylightSeconds)
        optional(sunshineSeconds)
        optional(uvIndexMax)
        writeDouble(precipitationSumMm)
        writeDouble(rainSumMm)
        writeDouble(snowfallSumCm)
        writeDouble(precipitationHours)
        optional(precipitationProbabilityMax)
        writeDouble(windMaxKmh)
        writeDouble(gustMaxKmh)
        writeInt(windDominantDeg)
    }

    private fun DataOutputStream.writeAir(air: AirQuality) = with(air) {
        writeLong(time)
        optional(usAqi)
        optional(europeanAqi)
        optional(pm25)
        optional(pm10)
        optional(ozone)
        optional(nitrogenDioxide)
        optional(sulphurDioxide)
        optional(carbonMonoxide)
        optional(dust)
        optional(uvIndex)
        count(pollen.size, 16)
        for (sample in pollen) {
            text(sample.type.name)
            writeDouble(sample.grainsPerM3)
        }
        count(hourly.size, 1024)
        for (point in hourly) {
            writeLong(point.time)
            optional(point.usAqi)
            optional(point.europeanAqi)
        }
    }

    private fun DataOutputStream.writeAlert(alert: WeatherAlert) = with(alert) {
        text(id)
        text(event)
        text(headline)
        text(description)
        optional(instruction)
        text(severity.name)
        optional(onset)
        optional(expires)
        optional(senderName)
        text(source)
        optional(url)
    }

    fun read(stream: InputStream): WeatherBundle = DataInputStream(
        LimitedResponse(GZIPInputStream(stream, 8 * 1024), MAX_BYTES).buffered(),
    ).use {
        with(it) {
            if (readInt() != VERSION) throw IOException("Unknown weather snapshot version")
            val place = Place(
                id = text(), name = text(), region = stringOrNull(), country = stringOrNull(), countryCode = stringOrNull(),
                latitude = readDouble(), longitude = readDouble(), timezone = stringOrNull(), isCurrentLocation = readBoolean(),
            )
            val fetched = readLong()
            val zone = text()
            val offset = readInt()
            val model = text()
            val time = readLong()
            val temp = readDouble()
            val apparent = readDouble()
            val humidity = readInt()
            val dew = readDouble()
            val day = readBoolean()
            val code = readInt()
            val current = CurrentWeather(
                time, temp, apparent, humidity, dew, day, Condition.fromWmo(code), code,
                precipitationMm = readDouble(), rainMm = readDouble(), showersMm = readDouble(), snowfallCm = readDouble(),
                cloudCover = readInt(), pressureHpa = readDouble(), surfacePressureHpa = readDouble(),
                windKmh = readDouble(), gustKmh = readDouble(), windDirectionDeg = readInt(),
                visibilityM = doubleOrNull(), uvIndex = doubleOrNull(),
            )
            val hours = count(1024)
            val extended = readBoolean()
            val hourly = List(hours) {
                val hour = readLong()
                val temperature = readDouble()
                val feels = readDouble()
                val probability = intOrNull()
                val precipitation = readDouble()
                val wmo = readInt()
                val isDay = readBoolean()
                if (extended) {
                    HourlyPoint(hour, temperature, feels, readInt(), readDouble(), probability, precipitation,
                        readDouble(), Condition.fromWmo(wmo), wmo, isDay, readInt(), readDouble(), readDouble(),
                        readInt(), doubleOrNull(), doubleOrNull(), readDouble())
                } else {
                    HourlyPoint(time = hour, temperatureC = temperature, apparentC = feels,
                        precipitationProbability = probability, precipitationMm = precipitation,
                        condition = Condition.fromWmo(wmo), weatherCode = wmo, isDay = isDay)
                }
            }
            val daily = List(count(64)) {
                val epochDay = readLong()
                val wmo = readInt()
                DailyPoint(
                    epochDay, Condition.fromWmo(wmo), wmo,
                    maxC = readDouble(), minC = readDouble(), apparentMaxC = readDouble(), apparentMinC = readDouble(),
                    sunrise = longOrNull(), sunset = longOrNull(), daylightSeconds = readDouble(),
                    sunshineSeconds = doubleOrNull(), uvIndexMax = doubleOrNull(), precipitationSumMm = readDouble(),
                    rainSumMm = readDouble(), snowfallSumCm = readDouble(), precipitationHours = readDouble(),
                    precipitationProbabilityMax = intOrNull(), windMaxKmh = readDouble(), gustMaxKmh = readDouble(),
                    windDominantDeg = readInt(),
                )
            }
            val minutes = List(count(1024)) { MinutelyPoint(readLong(), readDouble()) }
            val air = if (!readBoolean()) null else AirQuality(
                time = readLong(), usAqi = intOrNull(), europeanAqi = intOrNull(),
                pm25 = doubleOrNull(), pm10 = doubleOrNull(), ozone = doubleOrNull(), nitrogenDioxide = doubleOrNull(),
                sulphurDioxide = doubleOrNull(), carbonMonoxide = doubleOrNull(), dust = doubleOrNull(), uvIndex = doubleOrNull(),
                pollen = List(count(16)) { Pollen(PollenType.valueOf(text()), readDouble()) },
                hourly = List(count(1024)) { AqiPoint(readLong(), intOrNull(), intOrNull()) },
            )
            val alerts = List(count(16_384)) {
                WeatherAlert(
                    id = text(), event = text(), headline = text(), description = text(), instruction = stringOrNull(),
                    severity = AlertSeverity.valueOf(text()), onset = longOrNull(), expires = longOrNull(),
                    senderName = stringOrNull(), source = text(), url = stringOrNull(),
                )
            }
            if (read() != -1) throw IOException("Trailing weather snapshot data")
            WeatherBundle(place, fetched, zone, offset, model, current, hourly, daily, minutes, air, alerts)
        }
    }

    private fun DataOutputStream.text(s: String) {
        val bytes = s.encodeToByteArray()
        if (bytes.size > MAX_TEXT) throw IOException("Weather text too long")
        writeInt(bytes.size)
        write(bytes)
    }
    private fun DataOutputStream.optional(s: String?) { writeBoolean(s != null); if (s != null) text(s) }
    private fun DataOutputStream.optional(n: Int?) { writeBoolean(n != null); if (n != null) writeInt(n) }
    private fun DataOutputStream.optional(n: Long?) { writeBoolean(n != null); if (n != null) writeLong(n) }
    private fun DataOutputStream.optional(n: Double?) = writeDouble(n ?: Double.NaN)
    private fun DataOutputStream.count(value: Int, max: Int) {
        if (value !in 0..max) throw IOException("Invalid weather snapshot length")
        writeInt(value)
    }
    private fun DataInputStream.count(max: Int): Int = readInt().also {
        if (it !in 0..max) throw IOException("Invalid weather snapshot length")
    }
    private fun DataInputStream.text(): String = ByteArray(count(MAX_TEXT)).also(::readFully).decodeToString()
    private fun DataInputStream.stringOrNull() = if (readBoolean()) text() else null
    private fun DataInputStream.intOrNull() = if (readBoolean()) readInt() else null
    private fun DataInputStream.longOrNull() = if (readBoolean()) readLong() else null
    private fun DataInputStream.doubleOrNull() = readDouble().takeUnless(Double::isNaN)
}
