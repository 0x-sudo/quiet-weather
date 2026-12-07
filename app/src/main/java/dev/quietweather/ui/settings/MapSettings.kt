package dev.quietweather.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import dev.quietweather.data.MapPrefs
import dev.quietweather.data.MapTheme
import dev.quietweather.model.Place
import dev.quietweather.ui.radar.RadarPreviewCard
import dev.quietweather.ui.theme.isAppInDarkTheme
import kotlin.math.roundToInt

private val tone = ManagementTone.TERTIARY
private val mapThemes = listOf(
    Choice(MapTheme.THEMED, R.string.settings_map_themed),
    Choice(MapTheme.LIGHT, R.string.settings_light),
    Choice(MapTheme.DARK, R.string.settings_dark),
    Choice(MapTheme.BRIGHT, R.string.settings_map_bright),
    Choice(MapTheme.FIORD, R.string.settings_map_fiord),
)

internal fun SettingsControls.mapsPage(place: Place?, open: (SettingsPage) -> Unit) = listOf(
    SettingGroup(null, listOf(
        SettingRow(R.string.settings_preview_map, R.drawable.ic_radar, "live basemap preview") { position ->
            if (place == null) {
                SettingsLink(
                    stringResource(R.string.settings_preview_map), R.drawable.ic_radar, tone, position,
                    description = stringResource(R.string.settings_preview_map_no_places),
                )
            } else {
                RadarPreviewCard(
                    place, isAppInDarkTheme(settings), { open(SettingsPage.MAP_PREVIEW) },
                    Modifier.heightIn(min = 200.dp),
                )
            }
        },
    )),
    SettingGroup(R.string.settings_basemap, listOf(
        choiceRow(R.string.settings_map_theme, R.drawable.ic_palette, tone, "basemap style follow app maplibre openfreemap",
            maps.theme, mapThemes,
        ) { value -> MapPrefs.update(actions.app) { it.copy(theme = value) } },
    )),
    SettingGroup(R.string.settings_radar, listOf(
        SettingRow(R.string.settings_radar_opacity, R.drawable.ic_visibility, "radar transparency alpha intensity overlay") { position ->
            val percent = (maps.radarOpacity * 100).roundToInt()
            SettingsControl(
                R.string.settings_radar_opacity, R.drawable.ic_visibility, tone, position,
                stringResource(R.string.settings_percent, percent),
            ) {
                SettingsSlider(R.string.settings_radar_opacity, maps.radarOpacity, 0.4f..1f, { value ->
                    MapPrefs.update(actions.app) { it.copy(radarOpacity = value) }
                }, onFinish = feedback::tick)
            }
        },
        SettingRow(R.string.settings_radar_colors, R.drawable.ic_palette, "colour palette universal blue", listOf(R.string.settings_universal_blue)) { position ->
            SettingsLink(
                stringResource(R.string.settings_radar_colors), R.drawable.ic_palette, tone, position,
                description = stringResource(R.string.settings_universal_blue),
            )
        },
        SettingRow(R.string.settings_radar_smooth, R.drawable.ic_air, "radar blur soften smooth tiles") { position ->
            SettingsSwitchRow(R.string.settings_radar_smooth, R.drawable.ic_air, tone, position, maps.smooth) { enabled ->
                feedback.toggle(enabled)
                MapPrefs.update(actions.app) { it.copy(smooth = enabled) }
            }
        },
        SettingRow(R.string.settings_radar_snow, R.drawable.ic_snow, "radar snow ice precipitation snow cover") { position ->
            SettingsSwitchRow(R.string.settings_radar_snow, R.drawable.ic_snow, tone, position, maps.snow) { enabled ->
                feedback.toggle(enabled)
                MapPrefs.update(actions.app) { it.copy(snow = enabled) }
            }
        },
    )),
    SettingGroup(R.string.settings_map_data, listOf(
        pageLink(SettingsPage.MAP_CREDITS, null, null, open, glyph = SettingsGlyph.DOCUMENT),
    )),
)
