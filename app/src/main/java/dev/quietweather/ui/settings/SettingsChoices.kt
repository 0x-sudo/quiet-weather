package dev.quietweather.ui.settings

import androidx.annotation.StringRes
import dev.quietweather.R
import dev.quietweather.data.ColorSource
import dev.quietweather.data.ForecastModel
import dev.quietweather.data.HomeSection
import dev.quietweather.data.Palette
import dev.quietweather.data.ThemeMode
import dev.quietweather.model.DistanceUnit
import dev.quietweather.model.PrecipUnit
import dev.quietweather.model.PressureUnit
import dev.quietweather.model.TempUnit
import dev.quietweather.model.WindUnit

internal data class Choice<T>(val value: T, @StringRes val label: Int, @StringRes val spokenLabel: Int? = null)

internal val themeChoices = listOf(
    Choice(ThemeMode.SYSTEM, R.string.settings_system),
    Choice(ThemeMode.LIGHT, R.string.settings_light),
    Choice(ThemeMode.DARK, R.string.settings_dark),
)

internal val colorChoices = listOf(
    Choice(ColorSource.DYNAMIC, R.string.settings_dynamic),
    Choice(ColorSource.WEATHER, R.string.settings_weather),
    Choice(ColorSource.PRESET, R.string.settings_preset),
)

internal val paletteChoices = listOf(
    Palette.SKY to R.string.settings_sky,
    Palette.SUNSET to R.string.settings_sunset,
    Palette.FOREST to R.string.settings_forest,
    Palette.LAVENDER to R.string.settings_lavender,
    Palette.SAND to R.string.settings_sand,
    Palette.MONO to R.string.settings_mono,
)

internal val temperatureChoices = listOf(
    Choice(TempUnit.C, R.string.settings_celsius, R.string.settings_spoken_celsius),
    Choice(TempUnit.F, R.string.settings_fahrenheit, R.string.settings_spoken_fahrenheit),
)

internal val windChoices = listOf(
    Choice(WindUnit.KMH, R.string.settings_kmh, R.string.settings_spoken_kmh),
    Choice(WindUnit.MS, R.string.settings_ms, R.string.settings_spoken_ms),
    Choice(WindUnit.MPH, R.string.settings_mph, R.string.settings_spoken_mph),
    Choice(WindUnit.KN, R.string.settings_kn, R.string.settings_spoken_kn),
    Choice(WindUnit.BEAUFORT, R.string.settings_beaufort, R.string.settings_spoken_beaufort),
)

internal val precipitationChoices = listOf(
    Choice(PrecipUnit.MM, R.string.settings_mm, R.string.settings_spoken_mm),
    Choice(PrecipUnit.IN, R.string.settings_in, R.string.settings_spoken_in),
)

internal val pressureChoices = listOf(
    Choice(PressureUnit.HPA, R.string.settings_hpa, R.string.settings_spoken_hpa),
    Choice(PressureUnit.INHG, R.string.settings_inhg, R.string.settings_spoken_inhg),
    Choice(PressureUnit.MMHG, R.string.settings_mmhg, R.string.settings_spoken_mmhg),
)

internal val distanceChoices = listOf(
    Choice(DistanceUnit.KM, R.string.settings_km, R.string.settings_spoken_km),
    Choice(DistanceUnit.MI, R.string.settings_mi, R.string.settings_spoken_mi),
)

internal val clockChoices = listOf(
    Choice<Boolean?>(null, R.string.settings_system),
    Choice<Boolean?>(false, R.string.settings_12h, R.string.settings_spoken_12h),
    Choice<Boolean?>(true, R.string.settings_24h, R.string.settings_spoken_24h),
)

internal val refreshChoices = listOf(
    Choice(30, R.string.settings_30min, R.string.settings_spoken_30min),
    Choice(60, R.string.settings_60min, R.string.settings_spoken_60min),
    Choice(120, R.string.settings_120min, R.string.settings_spoken_120min),
    Choice(180, R.string.settings_180min, R.string.settings_spoken_180min),
)

internal val modelChoices = listOf(
    Triple(ForecastModel.BEST_MATCH, R.string.settings_best_match, null),
    Triple(ForecastModel.ECMWF, R.string.settings_ecmwf, R.string.settings_ecmwf_desc),
    Triple(ForecastModel.GFS, R.string.settings_gfs, R.string.settings_gfs_desc),
    Triple(ForecastModel.ICON, R.string.settings_icon_model, R.string.settings_icon_model_desc),
    Triple(ForecastModel.GEM, R.string.settings_gem, R.string.settings_gem_desc),
    Triple(ForecastModel.METEO_FRANCE, R.string.settings_meteo_france, R.string.settings_meteo_france_desc),
    Triple(ForecastModel.UK_MET_OFFICE, R.string.settings_uk_met_office, R.string.settings_uk_met_office_desc),
    Triple(ForecastModel.JMA, R.string.settings_jma, R.string.settings_jma_desc),
)

internal val sectionLabels = mapOf(
    HomeSection.ALERTS to (R.string.settings_alerts to R.drawable.ic_alert),
    HomeSection.NOWCAST to (R.string.settings_nowcast to R.drawable.ic_umbrella),
    HomeSection.HOURLY to (R.string.settings_hourly to R.drawable.ic_clock),
    HomeSection.DAILY to (R.string.settings_daily to R.drawable.ic_calendar),
    HomeSection.AIR_QUALITY to (R.string.settings_air_quality to R.drawable.ic_air),
    HomeSection.DETAILS to (R.string.settings_details to R.drawable.ic_thermometer),
    HomeSection.SUN_MOON to (R.string.settings_sun_moon to R.drawable.ic_sunrise),
    HomeSection.RADAR to (R.string.settings_radar to R.drawable.ic_radar),
)

internal val mapAttributions = listOf(
    Triple(R.string.settings_credit_openfreemap, R.drawable.ic_places, "https://openfreemap.org/"),
    Triple(R.string.settings_credit_openmaptiles, R.drawable.ic_places, "https://openmaptiles.org/"),
    Triple(R.string.settings_credit_osm, R.drawable.ic_places, "https://www.openstreetmap.org/copyright"),
    Triple(R.string.settings_credit_rainviewer, R.drawable.ic_radar, "https://www.rainviewer.com/"),
    Triple(R.string.settings_credit_eccc, R.drawable.ic_umbrella, "https://eccc-msc.github.io/open-data/msc-geomet/readme_en/"),
    Triple(R.string.settings_credit_gibs, R.drawable.ic_cloud, "https://www.earthdata.nasa.gov/data/tools/gibs"),
    Triple(R.string.settings_credit_nws, R.drawable.ic_alert, "https://www.weather.gov/"),
    Triple(R.string.settings_credit_meteoalarm, R.drawable.ic_alert, "https://www.meteoalarm.org/"),
    Triple(R.string.settings_credit_maplibre, R.drawable.ic_radar, "https://maplibre.org/"),
)

internal val attributions = listOf(
    Triple(R.string.settings_credit_open_meteo, R.drawable.ic_cloud, "https://open-meteo.com/en/terms"),
) + mapAttributions + listOf(
    Triple(R.string.settings_credit_solar, R.drawable.ic_palette, "https://www.figma.com/community/file/1166831539721848736/solar-icons-set"),
    Triple(R.string.settings_credit_font, R.drawable.ic_info, "https://fonts.google.com/specimen/Google+Sans+Flex"),
    Triple(R.string.settings_credit_androidx, R.drawable.ic_info, "https://source.android.com/docs/setup/about/licenses"),
)
