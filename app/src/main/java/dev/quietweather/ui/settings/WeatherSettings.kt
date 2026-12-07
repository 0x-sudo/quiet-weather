package dev.quietweather.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import dev.quietweather.R
import dev.quietweather.data.HomeSection
import dev.quietweather.model.UnitPrefs

private val tone = ManagementTone.SECONDARY

internal fun SettingsControls.unitsPage(): List<SettingGroup> {
    val units = settings.units
    fun update(transform: UnitPrefs.() -> UnitPrefs) = actions.update { it.copy(units = it.units.transform()) }
    return listOf(
        SettingGroup(R.string.settings_measurements, listOf(
            choiceRow(R.string.settings_temperature, R.drawable.ic_thermometer, tone, "metric imperial", units.temp,
                temperatureChoices) { value -> update { copy(temp = value) } },
            choiceRow(R.string.settings_wind, R.drawable.ic_wind, tone, "wind velocity metric imperial", units.wind,
                windChoices) { value -> update { copy(wind = value) } },
            choiceRow(R.string.settings_precipitation, R.drawable.ic_umbrella, tone, "rain snow rainfall metric imperial", units.precip,
                precipitationChoices) { value -> update { copy(precip = value) } },
            choiceRow(R.string.settings_pressure, R.drawable.ic_pressure, tone, "barometer metric imperial", units.pressure,
                pressureChoices) { value -> update { copy(pressure = value) } },
            choiceRow(R.string.settings_distance, R.drawable.ic_places, tone, "visibility metric imperial", units.distance,
                distanceChoices) { value -> update { copy(distance = value) } },
        )),
        SettingGroup(R.string.settings_time, listOf(
            choiceRow(R.string.settings_clock, R.drawable.ic_clock, tone, "time am pm 12h 24h", units.clock24,
                clockChoices) { value -> update { copy(clock24 = value) } },
        )),
    )
}

internal fun SettingsControls.modelPage(): List<SettingGroup> = listOf(
    SettingGroup(R.string.settings_choose_model, modelChoices.map { (model, name, description) ->
        SettingRow(name, R.drawable.ic_cloud, "data provider forecast model", terms = listOfNotNull(description)) { position ->
            SettingsRadioRow(name, description, position, settings.model == model) {
                if (settings.model != model) {
                    feedback.tick()
                    actions.update { it.copy(model = model) }
                }
            }
        }
    }),
)

internal fun SettingsControls.homeSectionsPage(): List<SettingGroup> {
    val visible = settings.sections.distinct()
    fun sectionRow(section: HomeSection, index: Int?) = sectionLabels.getValue(section).let { (label, icon) ->
        SettingRow(label, icon, "home sections show hide reorder dashboard") { position ->
            val title = stringResource(label)
            val shown = index != null
            SettingsLink(title, icon, tone, position, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsSwitch(
                        checked = shown,
                        label = title,
                        onChange = { checked ->
                            feedback.toggle(checked)
                            actions.update {
                                val remaining = it.sections - section
                                it.copy(sections = if (checked) remaining + section else remaining)
                            }
                        },
                    )
                    if (index != null && visible.size > 1) key(section) {
                        ManagementActions(stringResource(R.string.settings_section_actions, title)) { dismiss ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.settings_move_up, title)) },
                                leadingIcon = { ManagementIcon(R.drawable.ic_arrow_up) },
                                enabled = index > 0,
                                onClick = { dismiss(); moveSection(section, -1) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.settings_move_down, title)) },
                                leadingIcon = { ManagementIcon(R.drawable.ic_arrow_down) },
                                enabled = index < visible.lastIndex,
                                onClick = { dismiss(); moveSection(section, 1) },
                            )
                        }
                    }
                }
            })
        }
    }
    val hidden = HomeSection.entries - visible.toSet()
    return listOfNotNull(
        SettingGroup(R.string.settings_visible_sections, visible.mapIndexed { index, section -> sectionRow(section, index) })
            .takeIf { visible.isNotEmpty() },
        SettingGroup(R.string.settings_hidden_sections, hidden.map { sectionRow(it, null) })
            .takeIf { hidden.isNotEmpty() },
    )
}

private fun SettingsControls.moveSection(section: HomeSection, step: Int) {
    feedback.tick()
    actions.update { current ->
        val from = current.sections.indexOf(section)
        val to = from + step
        if (from < 0 || to !in current.sections.indices) current
        else current.copy(sections = current.sections.toMutableList().apply { add(to, removeAt(from)) })
    }
}
