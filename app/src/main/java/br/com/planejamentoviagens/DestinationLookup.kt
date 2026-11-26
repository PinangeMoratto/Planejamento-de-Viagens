package br.com.planejamentoviagens

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

internal data class Destination(val city: String, val region: String, val country: String) {
    val location: String get() = listOf(region, country).filter(String::isNotBlank).distinct().joinToString(", ")
    val label: String get() = if (location.isBlank()) city else "$city, $location"
    val key: String get() = normalize(label)
}

internal const val destinationLimit = 6

internal object DestinationCatalog {
    private data class Place(
        val destination: Destination,
        val population: Long,
        val cityKey: String,
        val searchKey: String
    )

    private class Index(val places: List<Place>) {
        val byPrefix = places.groupBy { it.cityKey.take(2) }
    }

    private val lock = Mutex()
    private var loaded: Index? = null

    private suspend fun load(context: Context): Index = lock.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            val countries = mutableMapOf<String, String>()
            context.assets.open("destinations.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                val places = lines.mapIndexedNotNull { index, line ->
                    if (index % 512 == 0) ensureActive()
                    val fields = line.split('\t', limit = 6)
                    if (fields.size != 6) return@mapIndexedNotNull null
                    val (city, ascii, code, region, population) = fields
                    val country = countries.getOrPut(code) {
                        Locale.forLanguageTag("und-$code").getDisplayCountry(searchLocale)
                    }
                    Place(Destination(city, region, country), population.toLongOrNull() ?: 0,
                        normalize(city), normalize("$city $ascii $region $country $code ${fields[5]}"))
                }.sortedByDescending { it.population }.toList()
                Index(places)
            }
        }.also { loaded = it }
    }

    suspend fun prepare(context: Context) {
        load(context)
    }

    suspend fun search(context: Context, term: String, selected: Set<String>): List<Destination> {
        val index = load(context)
        return withContext(Dispatchers.Default) {
            val words = term.split(' ')
            val candidates = index.byPrefix[term.take(2)].orEmpty().asSequence()
            val all = index.places.asSequence().onEach { ensureActive() }
            sequence {
                yieldAll(candidates.filter { it.cityKey == term })
                yieldAll(candidates.filter { it.cityKey.startsWith(term) })
                yieldAll(all.filter { place -> words.all { it in place.cityKey } })
                yieldAll(all.filter { place -> words.all { it in place.searchKey } })
            }.map { it.destination }
                .filterNot { it.key in selected }
                .distinctBy { it.key }
                .take(destinationLimit)
                .toList()
        }
    }
}

internal object OnlineDestinations {
    private val cache = LruCache<String, List<Destination>>(64)

    suspend fun search(query: String): List<Destination>? = withContext(Dispatchers.IO) {
        val key = query.lowercase(Locale.ROOT)
        cache.get(key)?.let { return@withContext it }
        delay(250)
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val address = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=12&language=pt"
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 2_500
            connection.readTimeout = 2_500
            connection.instanceFollowRedirects = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val response = JSONObject(body)
            if (response.optBoolean("error")) return@withContext null
            val entries = response.optJSONArray("results")
            val results = (0 until (entries?.length() ?: 0)).mapNotNull { i ->
                val entry = entries?.optJSONObject(i) ?: return@mapNotNull null
                val city = entry.optString("name")
                if (city.isBlank() || !entry.optString("feature_code").startsWith("PPL")) {
                    return@mapNotNull null
                }
                Destination(city, entry.optString("admin1"), entry.optString("country"))
            }.distinctBy { it.key }

            cache.put(key, results)
            results
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
