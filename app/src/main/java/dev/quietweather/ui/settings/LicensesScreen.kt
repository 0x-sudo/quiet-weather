package dev.quietweather.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.quietweather.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LicensesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val documents by produceState<List<Pair<String, String?>>?>(null, assets) {
        value = withContext(Dispatchers.IO) {
            val names = try {
                assets.list("licenses").orEmpty().sortedWith(compareBy({ it != "NOTICE" }, { it }))
            } catch (_: IOException) {
                emptyList()
            }
            names.map { name ->
                val text = try {
                    assets.open("licenses/$name").bufferedReader().use { it.readText().trim() }
                } catch (_: IOException) {
                    null
                }
                name to text
            }
        }
    }

    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    ManagementScaffold(stringResource(R.string.settings_licenses_title), stringResource(R.string.settings_back), onBack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            state = state,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val loaded = documents
            if (loaded.isNullOrEmpty()) {
                item {
                    Text(stringResource(if (loaded == null) R.string.settings_loading_licenses else R.string.settings_licenses_unavailable))
                }
            }
            val documents = loaded.orEmpty()
            documents.forEachIndexed { index, (name, _) ->
                item(key = "$name/link") {
                    SettingsLink(
                        title = licenseTitle(name),
                        icon = null,
                        tone = ManagementTone.PRIMARY,
                        position = RowPosition(index == 0, index == documents.lastIndex),
                        onClick = { scope.launch { state.scrollToItem(documents.size + index * 2) } },
                        glyph = SettingsGlyph.DOCUMENT,
                    )
                }
            }
            for ((name, text) in documents) {
                item(key = name) {
                    ManagementHeader(licenseTitle(name), Modifier.padding(top = 20.dp, bottom = 8.dp))
                }
                item(key = "$name/body") {
                    Text(
                        text ?: stringResource(R.string.settings_licenses_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun licenseTitle(name: String): String {
    val label = when (name) {
        "NOTICE" -> R.string.settings_notices
        "Apache-2.0.txt" -> R.string.settings_apache_license
        "OFL.txt", "OFL-1.1.txt" -> R.string.settings_font_license
        "Solar-Icons-CC-BY-4.0.txt" -> R.string.settings_credit_solar
        "MapLibre-Native-BSD-2-Clause.txt" -> R.string.settings_maplibre_native_license
        "MapLibre-Compose-BSD-3-Clause.txt" -> R.string.settings_maplibre_compose_license
        else -> return name
    }
    return stringResource(label)
}
