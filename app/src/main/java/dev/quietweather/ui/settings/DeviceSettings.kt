package dev.quietweather.ui.settings

import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.quietweather.R
import dev.quietweather.data.FeedbackPrefs
import dev.quietweather.data.FeedbackSounds
import dev.quietweather.data.HapticIntensity
import dev.quietweather.data.WidgetBackgroundStyle

private val hapticChoices = listOf(
    Choice(HapticIntensity.OFF, R.string.settings_off),
    Choice(HapticIntensity.SUBTLE, R.string.settings_subtle),
    Choice(HapticIntensity.NORMAL, R.string.settings_normal),
)
private val soundChoices = listOf(
    Choice(FeedbackSounds.AUTO, R.string.settings_auto),
    Choice(FeedbackSounds.ON, R.string.settings_on),
    Choice(FeedbackSounds.OFF, R.string.settings_off),
)
private val backgroundChoices = listOf(
    Choice(WidgetBackgroundStyle.SOLID, R.string.widget_background_solid),
    Choice(WidgetBackgroundStyle.TRANSLUCENT, R.string.widget_background_translucent),
    Choice(WidgetBackgroundStyle.TRANSPARENT, R.string.widget_background_transparent),
)

internal fun SettingsControls.feedbackPage() = listOf(
    SettingGroup(null, listOf(
        SettingRow(R.string.settings_haptics, null, "vibrate vibration touch feedback intensity", glyph = SettingsGlyph.HAPTICS) { position ->
            SettingsControl(
                R.string.settings_haptics, null, ManagementTone.PRIMARY, position,
                glyph = SettingsGlyph.HAPTICS,
            ) {
                ConnectedChoices(sound.haptics, hapticChoices) { value ->
                    if (value == HapticIntensity.OFF) feedback.toggle(false)
                    FeedbackPrefs.update(actions.app) { it.copy(haptics = value) }
                    if (value != HapticIntensity.OFF) feedback.tick()
                }
            }
        },
        choiceRow(R.string.settings_sounds, null, ManagementTone.PRIMARY, "audio confirmation chime quiet mute",
            sound.sounds, soundChoices, glyph = SettingsGlyph.SOUND,
        ) { value -> FeedbackPrefs.update(actions.app) { it.copy(sounds = value) } },
    )),
)

internal fun SettingsControls.widgetsPage() = listOf(
    SettingGroup(null, listOf(
        choiceRow(R.string.settings_widget_refresh, R.drawable.ic_refresh, ManagementTone.SECONDARY,
            "workmanager schedule minutes frequency update", settings.refreshMinutes, refreshChoices,
        ) { value -> actions.update { it.copy(refreshMinutes = value) } },
        choiceRow(R.string.settings_widget_background, R.drawable.ic_palette, ManagementTone.SECONDARY,
            "style appearance launcher widget default", settings.widgetBackgroundStyle, backgroundChoices,
        ) { value -> actions.update { it.copy(widgetBackgroundStyle = value) } },
    )),
)

internal fun SettingsControls.locationPage() = listOf(
    SettingGroup(null, listOf(
        SettingRow(R.string.settings_current_location, R.drawable.ic_my_location, "gps device automatic geolocation nearby") { position ->
            SettingsSwitchRow(
                R.string.settings_current_location, R.drawable.ic_my_location, ManagementTone.TERTIARY, position,
                checked = settings.useCurrentLocation,
                emphasized = true,
                onChange = setCurrentLocation,
            )
        },
        SettingRow(R.string.settings_permission, R.drawable.ic_location, "gps android permissions privacy authorize access") { position ->
            SettingsLink(
                title = stringResource(R.string.settings_permission),
                icon = R.drawable.ic_location,
                tone = ManagementTone.TERTIARY,
                position = position,
                description = stringResource(if (hasPermission) R.string.settings_permission_allowed else R.string.settings_permission_missing),
                onClick = actions::openAppSettings,
            )
        },
    )),
)

internal fun SettingsControls.aboutPage(open: (SettingsPage) -> Unit) = listOf(
    SettingGroup(null, listOf(
        SettingRow(R.string.settings_version, R.drawable.ic_info, "build release quiet weather version number") { position ->
            val app = actions.app
            @Suppress("DEPRECATION")
            val version = remember(app) { app.packageManager.getPackageInfo(app.packageName, 0).versionName }
            SettingsLink(
                title = stringResource(R.string.settings_version),
                icon = R.drawable.ic_info,
                tone = ManagementTone.PRIMARY,
                position = position,
                description = version,
            )
        },
        pageLink(SettingsPage.CREDITS, R.drawable.ic_cloud, R.string.settings_credits_summary, open),
        pageLink(SettingsPage.LICENSES, null, null, open, glyph = SettingsGlyph.DOCUMENT),
    )),
)

internal fun SettingsControls.creditsPage(credits: List<Triple<Int, Int, String>>, tone: ManagementTone) = listOf(
    SettingGroup(null, credits.map { (name, icon, url) ->
        val glyph = when (name) {
            R.string.settings_credit_font -> SettingsGlyph.WEIGHT
            R.string.settings_credit_androidx -> SettingsGlyph.CODE
            else -> null
        }
        SettingRow(name, icon, "credit attribution license provider", glyph = glyph) { position ->
            SettingsLink(
                title = stringResource(name),
                icon = icon,
                tone = tone,
                position = position,
                external = true,
                onClick = { actions.openUrl(url) },
                glyph = glyph,
            )
        }
    }),
)
