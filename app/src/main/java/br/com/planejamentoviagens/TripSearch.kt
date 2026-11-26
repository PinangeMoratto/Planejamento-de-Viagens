package br.com.planejamentoviagens

import android.content.Context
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.TimeZone

internal val searchLocale: Locale = Locale.forLanguageTag("pt-BR")
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")
private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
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

private data class Destination(
    val city: String, val region: String, val country: String,
    val population: Long, val cityKey: String, val searchKey: String
) {
    val location: String get() = listOf(region, country).filter(String::isNotBlank).distinct().joinToString(", ")
    val label: String get() = if (location.isBlank()) city else "$city, $location"
}

private object DestinationCatalog {
    private val lock = Mutex()
    private var loaded: List<Destination>? = null

    suspend fun load(context: Context): List<Destination> = lock.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            val countries = mutableMapOf<String, String>()
            context.assets.open("destinations.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.mapNotNull { line ->
                    val parts = line.split('\t', limit = 6)
                    if (parts.size != 6) return@mapNotNull null
                    val (city, ascii, code, region, population) = parts
                    val country = countries.getOrPut(code) { Locale("", code).getDisplayCountry(searchLocale) }
                    Destination(city, region, country, population.toLongOrNull() ?: 0,
                        normalize(city), normalize("$city $ascii $region $country $code ${parts[5]}"))
                }.toList()
            }
        }.also { loaded = it }
    }

    suspend fun search(context: Context, query: String, selected: List<String>): List<Destination> {
        val term = normalize(query)
        if (term.length < 2) return emptyList()
        val data = load(context)
        return withContext(Dispatchers.Default) {
            val words = term.split(' ')
            val selection = selected.toSet()
            data.asSequence().mapIndexedNotNull { index, place ->
                if (index % 512 == 0) ensureActive()
                val rank = when {
                    place.cityKey == term -> 0
                    place.cityKey.startsWith(term) -> 1
                    words.all { it in place.cityKey } -> 2
                    words.all { it in place.searchKey } -> 3
                    else -> return@mapIndexedNotNull null
                }
                if (place.label in selection) null else rank to place
            }.sortedWith(compareBy<Pair<Int, Destination>> { it.first }.thenByDescending { it.second.population })
                .map { it.second }.distinctBy { it.label }.take(6).toList()
        }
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
    var matches by remember { mutableStateOf(emptyList<Destination>()) }
    var completedQuery by remember { mutableStateOf<String?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    val canSearch = normalize(query).length >= 2
    LaunchedEffect(query, selected, context) {
        if (!canSearch) return@LaunchedEffect
        unavailable = false
        completedQuery = null
        delay(150)
        try {
            matches = DestinationCatalog.search(context, query, selected)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: java.io.IOException) {
            unavailable = true
        }
        completedQuery = query
    }
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), label = { Text("Destinos") },
        placeholder = { Text("Digite o nome da cidade") }, singleLine = true)

    if (canSearch) {
        when {
            completedQuery != query -> LinearProgressIndicator(Modifier.fillMaxWidth())
            unavailable -> Text("O catálogo de destinos está indisponível.", color = MaterialTheme.colorScheme.error)
            matches.isEmpty() -> Text("Nenhuma cidade encontrada.", color = Muted)
            else -> {
                Surface(shape = CardShape, color = androidx.compose.ui.graphics.Color.White) {
                    Column {
                        matches.forEach { destination ->
                            SearchResult(destination.city, destination.location) { onSelect(destination.label) }
                        }
                    }
                }
                Text("Dados geográficos: GeoNames · CC BY 4.0",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
            }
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
