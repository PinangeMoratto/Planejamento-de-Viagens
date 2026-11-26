package br.com.planejamentoviagens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.TimeZone

internal val searchLocale: Locale = Locale.forLanguageTag("pt-BR")
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")
internal fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
    .replace(marks, "").lowercase(Locale.ROOT).replace(separators, " ").trim()

internal data class SearchOption(val value: String, val title: String, val detail: String) {
    val searchable = normalize("$title $value $detail")
}

internal fun deviceCurrency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }
    .getOrElse { Currency.getInstance(searchLocale).currencyCode }

internal fun currencyOptions(): List<SearchOption> = Currency.getAvailableCurrencies()
    .filter { it.defaultFractionDigits >= 0 }
    .sortedBy { it.currencyCode }
    .map { SearchOption(it.currencyCode, it.getDisplayName(searchLocale), it.currencyCode) }

internal suspend fun zoneOptions(date: LocalDate): List<SearchOption> = withContext(Dispatchers.Default) {
    (ZoneId.getAvailableZoneIds() + ZoneId.systemDefault().id).sorted().map { id ->
        val zone = ZoneId.of(id)
        val day = date.atTime(12, 0).atZone(zone)
        val offset = day.offset.id.replace("Z", "+00:00")
        val timeZone = TimeZone.getTimeZone(id)
        val localName = timeZone.getDisplayName(zone.rules.isDaylightSavings(day.toInstant()), TimeZone.LONG, searchLocale)
        SearchOption(id, id.substringAfterLast('/').replace('_', ' '), "$id · UTC$offset · $localName")
    }
}

@Composable
internal fun DestinationField(
    selected: List<String>,
    query: String,
    onQuery: (String) -> Unit,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val input = query.trim()
    val term = remember(input) { normalize(input) }
    val canSearch = term.length >= 2
    val canSearchOnline = term.length >= 3
    val selectedKeys = remember(selected) { selected.map(::normalize).toSet() }
    var localResults by remember(term, selectedKeys) { mutableStateOf<List<Destination>?>(null) }
    var localFailed by remember(term, selectedKeys) { mutableStateOf(false) }
    var onlineResults by remember(input) { mutableStateOf<List<Destination>?>(null) }
    var onlineFinished by remember(input) { mutableStateOf(false) }

    LaunchedEffect(context) {
        try {
            DestinationCatalog.prepare(context)
        } catch (_: IOException) {
            // The online search stays available if the bundled catalog cannot be opened.
        }
    }
    LaunchedEffect(context, term, selectedKeys) {
        if (!canSearch) return@LaunchedEffect
        try {
            localResults = DestinationCatalog.search(context, term, selectedKeys)
        } catch (_: IOException) {
            localFailed = true
        }
    }
    LaunchedEffect(input) {
        if (!canSearchOnline) return@LaunchedEffect
        onlineResults = OnlineDestinations.search(input)
        onlineFinished = true
    }

    val matches = remember(localResults, onlineResults, selectedKeys) {
        (onlineResults.orEmpty() + localResults.orEmpty()).asSequence()
            .filterNot { it.key in selectedKeys }
            .distinctBy { it.key }
            .take(destinationLimit)
            .toList()
    }
    val searching = (localResults == null && !localFailed) || (canSearchOnline && !onlineFinished)
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), label = { Text("Destinos") },
        placeholder = { Text("Digite o nome da cidade") }, singleLine = true)

    if (canSearch) {
        when {
            matches.isNotEmpty() -> {
                Surface(shape = CardShape, color = androidx.compose.ui.graphics.Color.White) {
                    Column {
                        matches.forEach { destination ->
                            key(destination.key) {
                                SearchResult(destination.city, destination.location) { onSelect(destination.label) }
                            }
                        }
                    }
                }
                Text(
                    if (onlineResults.isNullOrEmpty()) "Dados geográficos: GeoNames · CC BY 4.0"
                    else "Busca online: Open-Meteo · GeoNames · CC BY 4.0",
                    style = MaterialTheme.typography.labelSmall, color = Muted
                )
            }
            searching -> LinearProgressIndicator(Modifier.fillMaxWidth())
            localFailed && onlineResults == null ->
                Text("A pesquisa de destinos está indisponível.", color = Muted)
            canSearchOnline && onlineResults == null ->
                Text("Nenhuma cidade encontrada no catálogo offline.", color = Muted)
            else -> Text("Nenhuma cidade encontrada.", color = Muted)
        }
    }
    selected.forEach { destination ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(destination, Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onRemove(destination) }) { Text("Remover") }
        }
    }
}

@Composable
internal fun CatalogField(
    label: String, selection: String, options: List<SearchOption>, select: (String) -> Unit,
    enabled: Boolean = true
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selected = options.find { it.value == selection }
    OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Text(label, fontWeight = FontWeight.Bold)
            Text(selected?.let {
                if (it.value == it.title) it.title else "${it.title} · ${it.value}"
            } ?: selection, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (expanded && enabled) {
        Dialog(onDismissRequest = { expanded = false }) {
            Surface(shape = CardShape, color = Paper) {
                var query by rememberSaveable { mutableStateOf("") }
                val words = remember(query) { normalize(query).split(' ').filter(String::isNotBlank) }
                val filtered = remember(options, words) {
                    options.filter { option -> words.all { it in option.searchable } }
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 470.dp).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    OutlinedTextField(query, { query = it }, label = { Text("Pesquisar") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    when {
                        options.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        filtered.isEmpty() -> Text("Nenhum resultado encontrado.", color = Muted)
                        else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(filtered, key = { it.value }) { option ->
                                SearchResult(option.title, option.detail, option.value == selection) {
                                    select(option.value)
                                    expanded = false
                                }
                            }
                        }
                    }
                    TextButton(onClick = { expanded = false }) { Text("Fechar") }
                }
            }
        }
    }
}

@Composable
private fun SearchResult(title: String, detail: String, selected: Boolean = false, pick: () -> Unit) {
    Surface(onClick = pick, color = if (selected) Mint else androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(title, color = Ink, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
