package dev.quietweather.data.net

import android.net.Uri
import dev.quietweather.model.AirQuality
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

internal object OpenMeteo {
    private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    private const val AIR = "https://air-quality-api.open-meteo.com/v1/air-quality"
    private const val SEARCH = "https://geocoding-api.open-meteo.com/v1/search"
    private const val CURRENT_FIELDS =
        "temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,is_day,weather_code," +
            "cloud_cover,pressure_msl," +
            "wind_speed_10m,wind_gusts_10m,wind_direction_10m,visibility,uv_index"
    private const val HOURLY_FIELDS =
        "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,is_day"
    private const val DAILY_FIELDS =
        "weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min," +
            "sunrise,sunset,daylight_duration,uv_index_max,precipitation_sum,rain_sum," +
            "snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max," +
            "wind_gusts_10m_max,wind_direction_10m_dominant"
    private const val AIR_FIELDS =
        "us_aqi,european_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide," +
            "uv_index,alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen"
    private const val STANDARD_PRESSURE = 1013.25
    private val currentFallbacks = listOf("relative_humidity_2m", "dew_point_2m", "cloud_cover", "pressure_msl",
        "wind_speed_10m", "wind_gusts_10m", "wind_direction_10m")
    private val pollenFields = listOf(
        PollenType.ALDER to "alder_pollen",
        PollenType.BIRCH to "birch_pollen",
        PollenType.GRASS to "grass_pollen",
        PollenType.MUGWORT to "mugwort_pollen",
        PollenType.OLIVE to "olive_pollen",
        PollenType.RAGWEED to "ragweed_pollen",
    )

    suspend fun forecast(place: Place, model: String): ForecastJson {
        val url = weatherUrl(FORECAST, place)
            .appendQueryParameter("models", model)
            .appendQueryParameter("forecast_days", "16")
            .appendQueryParameter("temperature_unit", "celsius")
            .appendQueryParameter("wind_speed_unit", "kmh")
            .appendQueryParameter("precipitation_unit", "mm")
            .appendQueryParameter("current", CURRENT_FIELDS)
            .appendQueryParameter("hourly", HOURLY_FIELDS)
            .appendQueryParameter("daily", DAILY_FIELDS)
            .appendQueryParameter("minutely_15", "precipitation")
            .appendQueryParameter("forecast_minutely_15", "16")
            .build().toString()
        val raw = Http.get(url)
        return withContext(Dispatchers.Default) {
            ForecastJson.parse(raw).also { forecast ->
                val current = forecast.current
                val missing = currentFallbacks.filter { current.number(it) == null }
                if (missing.isNotEmpty()) fillCurrentFallbacks(place, model, forecast, missing)
            }
        }
    }

    // Some models have no 15-minute value. Only those responses need the nearest hourly reading.
    private suspend fun fillCurrentFallbacks(place: Place, model: String, forecast: ForecastJson, missing: List<String>) {
        val current = forecast.current
        val now = current.getLong("time")
        val times = forecast.hourly.times
        val temperatures = forecast.hourly["temperature_2m"]
        val nearest = times.indices.filter {
            abs(times[it] - now) <= 3600 && temperatures.value(it) != null
        }.minByOrNull { abs(times[it] - now) } ?: return
        val target = times[nearest].toLong()
        val url = weatherUrl(FORECAST, place)
            .appendQueryParameter("models", model)
            .appendQueryParameter("hourly", missing.joinToString(","))
            .appendQueryParameter("past_hours", "2")
            .appendQueryParameter("forecast_hours", "2").build().toString()
        val extra = try {
            JSONObject(Http.get(url)).getJSONObject("hourly")
        } catch (_: IOException) {
            return
        } catch (_: JSONException) {
            return
        }
        val steps = extra.optJSONArray("time") ?: return
        val index = (0 until steps.length()).firstOrNull { steps.optLong(it) == target } ?: return
        for (key in missing) extra.optJSONArray(key)?.optDouble(index)?.takeIf(Double::isFinite)?.let { current.put(key, it) }
    }

    suspend fun air(place: Place): String = Http.get(
        weatherUrl(AIR, place)
            .appendQueryParameter("current", AIR_FIELDS)
            .build().toString(),
    )

    suspend fun search(query: String, language: String): String = Http.get(
        Uri.parse(SEARCH).buildUpon()
            .appendQueryParameter("name", query)
            .appendQueryParameter("count", "10")
            .appendQueryParameter("language", language.lowercase().ifBlank { "en" })
            .appendQueryParameter("format", "json")
            .build().toString(),
    )

    private fun weatherUrl(endpoint: String, place: Place): Uri.Builder = Uri.parse(endpoint).buildUpon()
        .appendQueryParameter("latitude", place.latitude.toString())
        .appendQueryParameter("longitude", place.longitude.toString())
        .appendQueryParameter("timeformat", "unixtime")
        .appendQueryParameter("timezone", "auto")

    fun parseForecast(
        raw: String,
        place: Place,
        model: String,
        fetchedAt: Long,
        air: AirQuality?,
        alerts: List<WeatherAlert>,
    ): WeatherBundle = parseForecast(ForecastJson.parse(raw), place, model, fetchedAt, air, alerts)

    fun parseForecast(
        forecast: ForecastJson, place: Place, model: String, fetchedAt: Long, air: AirQuality?, alerts: List<WeatherAlert>,
    ): WeatherBundle {
        val timezone = forecast.timezone
        val utcOffset = forecast.offset
        val hourly = parseHourly(forecast.hourly)
        val current = parseCurrent(forecast.current, hourly)
        val daily = parseDaily(forecast.daily, utcOffset)
        val minutely = forecast.minutely?.map { index, time ->
            number("precipitation", index)?.takeIf { time >= current.time }?.let { MinutelyPoint(time, it) }
        }.orEmpty()
        return WeatherBundle(
            place = if (place.timezone.isNullOrBlank()) place.copy(timezone = timezone) else place,
            fetchedAt = fetchedAt,
            timezone = timezone,
            utcOffsetSeconds = utcOffset,
            model = model,
            current = current,
            hourly = hourly,
            daily = daily,
            minutely15 = minutely,
            air = air,
            alerts = alerts,
        )
    }

    private fun parseCurrent(json: JSONObject, hourly: List<HourlyPoint>): CurrentWeather {
        val time = json.getLong("time") * 1_000
        val hour = hourly.minByOrNull { abs(it.time - time) }?.takeIf { abs(it.time - time) <= 3_600_000 }
        val temperature = json.number("temperature_2m") ?: hour?.temperatureC
            ?: throw JSONException("Missing current temperature")
        val code = json.number("weather_code")?.toInt() ?: hour?.weatherCode ?: -1
        val pressure = json.number("pressure_msl") ?: hour?.pressureHpa ?: STANDARD_PRESSURE
        val wind = json.number("wind_speed_10m") ?: hour?.windKmh ?: 0.0
        return CurrentWeather(
            time = time,
            temperatureC = temperature,
            apparentC = json.number("apparent_temperature") ?: hour?.apparentC ?: temperature,
            humidity = json.number("relative_humidity_2m")?.toInt() ?: hour?.humidity ?: 0,
            dewPointC = json.number("dew_point_2m") ?: hour?.dewPointC ?: temperature,
            isDay = json.number("is_day")?.let { it == 1.0 } ?: hour?.isDay ?: true,
            condition = Condition.fromWmo(code),
            weatherCode = code,
            precipitationMm = json.number("precipitation") ?: 0.0,
            rainMm = json.number("rain") ?: 0.0,
            showersMm = json.number("showers") ?: 0.0,
            snowfallCm = json.number("snowfall") ?: 0.0,
            cloudCover = json.number("cloud_cover")?.toInt() ?: hour?.cloudCover ?: 0,
            pressureHpa = pressure,
            surfacePressureHpa = json.number("surface_pressure") ?: pressure,
            windKmh = wind,
            gustKmh = json.number("wind_gusts_10m") ?: hour?.gustKmh ?: wind,
            windDirectionDeg = json.number("wind_direction_10m")?.toInt() ?: hour?.windDirectionDeg ?: 0,
            visibilityM = json.number("visibility"),
            uvIndex = json.number("uv_index"),
        )
    }

    private fun parseHourly(series: ForecastSeries): List<HourlyPoint> {
        val temperatures = series["temperature_2m"]
        val apparent = series["apparent_temperature"]
        val codes = series["weather_code"]
        val daylight = series["is_day"]
        val probability = series["precipitation_probability"]
        val precipitation = series["precipitation"]
        // Older offline snapshots can contain these extra hourly columns.
        val humidity = series["relative_humidity_2m"]
        val dew = series["dew_point_2m"]
        val snow = series["snowfall"]
        val clouds = series["cloud_cover"]
        val windSpeed = series["wind_speed_10m"]
        val gusts = series["wind_gusts_10m"]
        val direction = series["wind_direction_10m"]
        val visibility = series["visibility"]
        val uv = series["uv_index"]
        val pressure = series["pressure_msl"]
        return series.map { index, time ->
            val temperature = temperatures.value(index) ?: return@map null
            val code = codes.value(index)?.toInt() ?: -1
            val wind = windSpeed.value(index) ?: 0.0
            HourlyPoint(
                time = time,
                temperatureC = temperature,
                apparentC = apparent.value(index) ?: temperature,
                humidity = humidity.value(index)?.toInt() ?: 0,
                dewPointC = dew.value(index) ?: temperature,
                precipitationProbability = probability.value(index)?.toInt(),
                precipitationMm = precipitation.value(index) ?: 0.0,
                snowfallCm = snow.value(index) ?: 0.0,
                condition = Condition.fromWmo(code),
                weatherCode = code,
                isDay = daylight.value(index) != 0.0,
                cloudCover = clouds.value(index)?.toInt() ?: 0,
                windKmh = wind,
                gustKmh = gusts.value(index) ?: wind,
                windDirectionDeg = direction.value(index)?.toInt() ?: 0,
                visibilityM = visibility.value(index),
                uvIndex = uv.value(index),
                pressureHpa = pressure.value(index) ?: STANDARD_PRESSURE,
            )
        }
    }

    private fun parseDaily(series: ForecastSeries, utcOffset: Int): List<DailyPoint> = series.map { index, time ->
        val max = number("temperature_2m_max", index)
        val min = number("temperature_2m_min", index)
        val high = max ?: min ?: return@map null
        val low = min ?: high
        val code = number("weather_code", index)?.toInt() ?: -1
        val wind = number("wind_speed_10m_max", index) ?: 0.0
        DailyPoint(
            // Open-Meteo uses the response's fixed offset for daily boundaries, including across DST.
            epochDay = Math.floorDiv(time / 1_000 + utcOffset, 86_400L),
            condition = Condition.fromWmo(code),
            weatherCode = code,
            maxC = high,
            minC = low,
            apparentMaxC = number("apparent_temperature_max", index) ?: high,
            apparentMinC = number("apparent_temperature_min", index) ?: low,
            sunrise = epochMillis("sunrise", index),
            sunset = epochMillis("sunset", index),
            daylightSeconds = number("daylight_duration", index) ?: 0.0,
            sunshineSeconds = number("sunshine_duration", index),
            uvIndexMax = number("uv_index_max", index),
            precipitationSumMm = number("precipitation_sum", index) ?: 0.0,
            rainSumMm = number("rain_sum", index) ?: 0.0,
            snowfallSumCm = number("snowfall_sum", index) ?: 0.0,
            precipitationHours = number("precipitation_hours", index) ?: 0.0,
            precipitationProbabilityMax = number("precipitation_probability_max", index)?.toInt(),
            windMaxKmh = wind,
            gustMaxKmh = number("wind_gusts_10m_max", index) ?: wind,
            windDominantDeg = number("wind_direction_10m_dominant", index)?.toInt() ?: 0,
        )
    }

    fun parseAir(raw: String): AirQuality {
        val air = JSONObject(raw)
        val current = air.getJSONObject("current")
        val time = current.getLong("time") * 1_000
        return AirQuality(
            time = time,
            usAqi = current.number("us_aqi")?.toInt(),
            europeanAqi = current.number("european_aqi")?.toInt(),
            pm25 = current.number("pm2_5"),
            pm10 = current.number("pm10"),
            ozone = current.number("ozone"),
            nitrogenDioxide = current.number("nitrogen_dioxide"),
            sulphurDioxide = current.number("sulphur_dioxide"),
            carbonMonoxide = current.number("carbon_monoxide"),
            dust = current.number("dust"),
            uvIndex = current.number("uv_index"),
            pollen = pollenFields.mapNotNull { (type, field) ->
                current.number(field)?.let { Pollen(type, it) }
            },
            hourly = air.optJSONObject("hourly")?.let { legacy ->
                val times = legacy.getJSONArray("time")
                val us = legacy.optJSONArray("us_aqi")
                val eu = legacy.optJSONArray("european_aqi")
                buildList {
                    for (index in 0 until times.length()) {
                        val seconds = times.optLong(index, Long.MIN_VALUE)
                        if (seconds != Long.MIN_VALUE && seconds * 1000L >= time) {
                            add(AqiPoint(seconds * 1000L, us.value(index)?.toInt(), eu.value(index)?.toInt()))
                        }
                    }
                }
            }.orEmpty(),
        )
    }

    fun parseSearch(raw: String): List<Place> {
        val results = JSONObject(raw).optJSONArray("results") ?: return emptyList()
        return buildList(results.length()) {
            for (index in 0 until results.length()) {
                val result = results.getJSONObject(index)
                add(
                    Place(
                        id = "geo:${result.getLong("id")}",
                        name = result.getString("name"),
                        region = result.string("admin1"),
                        country = result.string("country"),
                        countryCode = result.string("country_code"),
                        latitude = result.getDouble("latitude"),
                        longitude = result.getDouble("longitude"),
                        timezone = result.string("timezone"),
                    ),
                )
            }
        }
    }

}

internal fun JSONObject.string(key: String): String? = opt(key) as? String

private fun JSONObject.number(key: String): Double? = optDouble(key).takeIf(Double::isFinite)

private fun JSONArray?.value(index: Int): Double? = this?.optDouble(index)?.takeIf(Double::isFinite)
