package br.com.planejamentoviagens

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

private const val repository = "PinangeMoratto/Planejamento-de-Viagens"
private const val releaseEndpoint = "https://api.github.com/repos/$repository/releases/latest"

internal data class AppUpdate(val version: String, val downloadUrl: String)

class AppUpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val installedVersion = application.packageManager
        .getPackageInfo(application.packageName, 0).versionName.orEmpty()
    private val _available = MutableStateFlow<AppUpdate?>(null)
    internal val available = _available.asStateFlow()
    private var dismissedVersion: String? = null
    private var check: Job? = null

    fun checkForUpdate() {
        if (check?.isActive == true || _available.value != null) return

        check = viewModelScope.launch {
            val update = fetchLatestUpdate(installedVersion)
            if (update?.version != dismissedVersion) _available.value = update
        }
    }

    fun dismiss() {
        dismissedVersion = _available.value?.version
        _available.value = null
    }
}

private suspend fun fetchLatestUpdate(installedVersion: String): AppUpdate? =
    withContext(Dispatchers.IO) {
        val connection = URL(releaseEndpoint).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 6_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Minhas-Viagens-Android")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseAppUpdate(installedVersion, JSONObject(body))
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }

private val versionPattern = Regex("""[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:\+[0-9A-Za-z.-]+)?""")

private data class AppVersion(val major: Long, val minor: Long, val patch: Long) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)

    companion object {
        fun parse(value: String): AppVersion? {
            val match = versionPattern.matchEntire(value.trim()) ?: return null
            val (major, minor, patch) = match.destructured
            return AppVersion(
                major.toLongOrNull() ?: return null,
                minor.toLongOrNull() ?: return null,
                patch.ifEmpty { "0" }.toLongOrNull() ?: return null
            )
        }
    }
}

internal fun parseAppUpdate(installedVersion: String, release: JSONObject): AppUpdate? {
    if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
    val installed = AppVersion.parse(installedVersion) ?: return null
    val tag = release.optString("tag_name")
    val published = AppVersion.parse(tag) ?: return null
    if (published <= installed) return null

    val version = tag.trimStart('v', 'V')
    val assets = release.optJSONArray("assets") ?: return null
    val links = (0 until assets.length()).mapNotNull { index ->
        val asset = assets.optJSONObject(index) ?: return@mapNotNull null
        val name = asset.optString("name")
        val link = asset.optString("browser_download_url")
        if (asset.optString("state") == "uploaded" && isReleaseApk(link, tag, name)) {
            AppUpdate(version, link) to name
        } else {
            null
        }
    }
    return (links.firstOrNull { it.second == "Minhas-Viagens-$version.apk" } ?: links.singleOrNull())?.first
}

private fun isReleaseApk(url: String, tag: String, name: String): Boolean {
    if (!name.endsWith(".apk", ignoreCase = true) || '/' in name || '\\' in name) return false
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.host == "github.com" &&
        uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
        uri.query == null && uri.fragment == null &&
        uri.path == "/$repository/releases/download/$tag/$name"
}

@Composable
internal fun AppUpdatePrompt(update: AppUpdate, dismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = dismiss,
        shape = CardShape,
        containerColor = Paper,
        title = { Text("Nova versão disponível") },
        text = { Text("A versão ${update.version} do Minhas Viagens está disponível. Deseja abrir o download do APK no GitHub?") },
        confirmButton = {
            TripAction("Baixar", onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)))
                    dismiss()
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "Não foi possível abrir o download.", Toast.LENGTH_SHORT).show()
                }
            })
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Agora não") } }
    )
}
