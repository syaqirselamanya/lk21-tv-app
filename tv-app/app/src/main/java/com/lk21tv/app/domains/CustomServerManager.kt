package com.lk21tv.app.domains

import android.content.Context
import android.net.Uri
import com.lk21tv.app.AdBlocker
import com.lk21tv.app.MirrorItem
import com.lk21tv.app.ResolvedStream
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

data class CustomServer(
    val id: String,
    val name: String,
    val urlTemplate: String,
    val enabled: Boolean = true
)

/**
 * Pengurus pelayan tersuai (Custom Servers / Website Lain).
 * Menyokong:
 *  1. Domain / Base URL biasa (cth: https://example.com atau https://example.com/embed)
 *  2. Template URL dengan placeholder {tmdb}, {imdb}, {season}, {episode}, {type}, {title}
 *  3. Pautan terus strim (.m3u8 / .mp4) atau halaman pemain web terus
 */
object CustomServerManager {

    private const val PREFS_NAME = "citeraloka_prefs"
    private const val KEY_CUSTOM_SERVERS = "custom_servers_json"

    fun getServers(context: Context): List<CustomServer> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_SERVERS, null) ?: return emptyList()
        val list = mutableListOf<CustomServer>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                val name = obj.optString("name").trim()
                val url = obj.optString("url").trim()
                val enabled = obj.optBoolean("enabled", true)
                if (name.isNotBlank() && url.isNotBlank()) {
                    list.add(CustomServer(id = id, name = name, urlTemplate = url, enabled = enabled))
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun getEnabledServers(context: Context): List<CustomServer> {
        return getServers(context).filter { it.enabled && it.urlTemplate.isNotBlank() }
    }

    fun saveServers(context: Context, servers: List<CustomServer>) {
        val arr = JSONArray()
        servers.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name.trim())
                    put("url", normalizeUrl(s.urlTemplate))
                    put("enabled", s.enabled)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_SERVERS, arr.toString())
            .apply()
        syncTrustedHosts(context)
    }

    fun addServer(context: Context, name: String, rawUrl: String): CustomServer? {
        val cleanUrl = normalizeUrl(rawUrl)
        if (cleanUrl.isBlank()) return null
        val cleanName = name.trim().ifBlank {
            extractHostLabel(cleanUrl).ifBlank { "Custom Server" }
        }
        val current = getServers(context).toMutableList()
        val entry = CustomServer(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            urlTemplate = cleanUrl,
            enabled = true
        )
        current.add(entry)
        saveServers(context, current)
        return entry
    }

    fun toggleServer(context: Context, id: String): Boolean {
        val current = getServers(context).toMutableList()
        var newState = true
        for (i in current.indices) {
            if (current[i].id == id) {
                newState = !current[i].enabled
                current[i] = current[i].copy(enabled = newState)
                break
            }
        }
        saveServers(context, current)
        return newState
    }

    fun removeServer(context: Context, id: String) {
        val filtered = getServers(context).filterNot { it.id == id }
        saveServers(context, filtered)
    }

    fun syncTrustedHosts(context: Context) {
        val hosts = getServers(context)
            .mapNotNull { extractHost(it.urlTemplate) }
            .filter { it.isNotBlank() }
        AdBlocker.setCustomTrustedHosts(hosts)
    }

    fun isCustomServerUrl(context: Context, url: String): Boolean {
        val host = extractHost(url) ?: return false
        return getServers(context).any { s ->
            val savedHost = extractHost(s.urlTemplate)
            savedHost != null && (host == savedHost || host.endsWith(".$savedHost"))
        }
    }

    fun buildMirrors(
        context: Context,
        tmdbId: Int,
        isSeries: Boolean,
        season: Int = 1,
        episode: Int = 1,
        imdbId: String = "",
        title: String = ""
    ): List<MirrorItem> {
        val enabled = getEnabledServers(context)
        if (enabled.isEmpty()) return emptyList()
        syncTrustedHosts(context)

        val result = mutableListOf<MirrorItem>()
        for (server in enabled) {
            val built = buildServerUrl(
                template = server.urlTemplate,
                tmdbId = tmdbId,
                isSeries = isSeries,
                season = season.coerceAtLeast(1),
                episode = episode.coerceAtLeast(1),
                imdbId = imdbId,
                title = title
            )
            if (built.isNotBlank()) {
                result.add(MirrorItem("CUSTOM • ${server.name}", built))
            }
        }
        return result
    }

    fun buildServerUrl(
        template: String,
        tmdbId: Int,
        isSeries: Boolean,
        season: Int = 1,
        episode: Int = 1,
        imdbId: String = "",
        title: String = ""
    ): String {
        val clean = normalizeUrl(template)
        if (clean.isBlank()) return ""

        val lower = clean.lowercase(Locale.ROOT)
        val hasPlaceholders = clean.contains("{tmdb}", ignoreCase = true) ||
            clean.contains("{imdb}", ignoreCase = true) ||
            clean.contains("{season}", ignoreCase = true) ||
            clean.contains("{episode}", ignoreCase = true) ||
            clean.contains("{type}", ignoreCase = true) ||
            clean.contains("{title}", ignoreCase = true)

        if (hasPlaceholders) {
            if (clean.contains("{tmdb}", ignoreCase = true) && tmdbId <= 0) return ""
            if (clean.contains("{imdb}", ignoreCase = true) && imdbId.isBlank()) return ""

            var resolved = clean
            if (isSeries && !resolved.contains("{season}", ignoreCase = true) && resolved.contains("/movie/{tmdb}", ignoreCase = true)) {
                resolved = resolved.replace("/movie/{tmdb}", "/tv/{tmdb}/{season}/{episode}", ignoreCase = true)
            }
            val encodedTitle = try {
                URLEncoder.encode(title.trim(), "UTF-8")
            } catch (_: Exception) {
                title.trim()
            }
            return resolved
                .replace("{tmdb}", tmdbId.toString(), ignoreCase = true)
                .replace("{imdb}", imdbId, ignoreCase = true)
                .replace("{season}", season.toString(), ignoreCase = true)
                .replace("{episode}", episode.toString(), ignoreCase = true)
                .replace("{type}", if (isSeries) "tv" else "movie", ignoreCase = true)
                .replace("{title}", encodedTitle, ignoreCase = true)
        }

        // Strim terus (.m3u8 / .mp4) atau URL penuh dengan query parameter
        if (lower.contains(".m3u8") || lower.contains(".mp4") || clean.contains("?")) {
            return clean
        }

        // Domain / base URL: auto-bina laluan embed standard apabila TMDB ID tersedia
        if (tmdbId > 0) {
            val trimmed = clean.trimEnd('/')
            val path = try {
                Uri.parse(trimmed).path?.trimEnd('/') ?: ""
            } catch (_: Exception) {
                ""
            }
            return when {
                path.endsWith("/embed", ignoreCase = true) ||
                    path.endsWith("/player", ignoreCase = true) ||
                    path.endsWith("/v2", ignoreCase = true) ||
                    path.endsWith("/v3", ignoreCase = true) -> {
                    if (isSeries) "$trimmed/tv/$tmdbId/$season/$episode" else "$trimmed/movie/$tmdbId"
                }
                path.isBlank() || path == "/" -> {
                    if (isSeries) "$trimmed/embed/tv/$tmdbId/$season/$episode" else "$trimmed/embed/movie/$tmdbId"
                }
                else -> trimmed
            }
        }

        return clean
    }

    fun resolveStream(embedUrl: String, serverName: String): ResolvedStream {
        val origin = extractOrigin(embedUrl)
        val isHls = embedUrl.contains(".m3u8", ignoreCase = true)
        return ResolvedStream(
            streamUrl = embedUrl,
            isDirectHls = isHls,
            referer = origin,
            serverName = serverName,
            isDirectWebEmbed = !isHls
        )
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun extractHost(url: String): String? {
        return try {
            Uri.parse(normalizeUrl(url)).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        } catch (_: Exception) {
            null
        }
    }

    private fun extractHostLabel(url: String): String {
        val host = extractHost(url) ?: return ""
        return host.substringBefore('.').replaceFirstChar { it.uppercase() }
    }

    private fun extractOrigin(url: String): String {
        return try {
            val uri = Uri.parse(normalizeUrl(url))
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return ""
            "$scheme://$host/"
        } catch (_: Exception) {
            ""
        }
    }
}
