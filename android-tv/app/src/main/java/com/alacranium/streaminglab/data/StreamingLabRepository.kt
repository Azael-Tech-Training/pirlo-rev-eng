package com.alacranium.streaminglab.data

import com.alacranium.streaminglab.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class StreamingLabRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun loadHome(serverUrl: String): HomePayload = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val base = normalizeServerUrl(serverUrl)
        val root = JSONObject(getJson("$base/api/v1/events"))
        val events = parseEvents(root.optJSONArray("events"))
        val rails = buildRails(events)
        val meta = root.optJSONObject("meta")

        HomePayload(
            events = events,
            rails = rails,
            featured = events.maxByOrNull { it.options.size },
            optionCount = root.optInt("optionCount", events.sumOf { it.options.size }),
            loadTimeMs = System.currentTimeMillis() - started,
            sourceLabel = base,
            sourceUrl = meta?.optString("sourceUrl").orEmpty().ifBlank { base },
            fetchedAt = meta?.optString("fetchedAt").orEmpty(),
            cacheHit = meta?.optBoolean("cacheHit") ?: false
        )
    }

    suspend fun resolve(serverUrl: String, optionUrl: String): ResolvedStream = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        val encoded = URLEncoder.encode(optionUrl, "UTF-8")
        val root = JSONObject(getJson("$base/api/v1/resolve?url=$encoded"))
        val resolved = ResolvedStream(
            type = root.optString("type"),
            url = root.optString("url"),
            kid = root.optString("kid"),
            key = root.optString("key"),
            hlsProxy = root.optString("hlsProxy")
        )
        if (resolved.url.isBlank()) error("La señal no devolvió una URL reproducible.")
        resolved
    }

    private fun parseEvents(arr: JSONArray?): List<EventItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<EventItem>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val title = e.optString("title").trim()
            if (title.isBlank()) continue
            val options = mutableListOf<EventOption>()
            val rawOptions = e.optJSONArray("options") ?: JSONArray()
            for (j in 0 until rawOptions.length()) {
                val o = rawOptions.getJSONObject(j)
                val url = o.optString("url").trim()
                if (url.isBlank()) continue
                options += EventOption(
                    label = o.optString("label").trim().ifBlank { "Señal ${j + 1}" },
                    url = url,
                    kind = o.optString("kind").trim()
                )
            }
            out += EventItem(
                title = title,
                time = e.optString("time").trim(),
                league = e.optString("league").trim(),
                options = options
            )
        }
        return out
    }

    private fun buildRails(events: List<EventItem>): List<LeagueRail> {
        val grouped = LinkedHashMap<String, MutableList<EventItem>>()
        for (event in events) {
            val name = event.league.ifBlank { "Otros" }
            val key = name.lowercase()
            grouped.getOrPut(key) { mutableListOf() }.add(event)
        }
        return grouped.values.map { list ->
            val name = list.first().league.ifBlank { "Otros" }
            LeagueRail(
                name = name,
                slug = slugify(name),
                events = list
            )
        }
    }

    private fun normalizeServerUrl(raw: String): String =
        raw.trim().trimEnd('/').ifBlank { BuildConfig.DEFAULT_SERVER_URL }

    private fun slugify(raw: String): String {
        val b = StringBuilder()
        var lastDash = false
        for (ch in raw.lowercase().trim()) {
            if (ch in 'a'..'z' || ch in '0'..'9') {
                b.append(ch)
                lastDash = false
            } else if (!lastDash && b.isNotEmpty()) {
                b.append('-')
                lastDash = true
            }
        }
        return b.toString().trim('-').ifBlank { "liga" }
    }

    private fun getJson(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android TV) StreamingLabTV/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("error") }.getOrNull().orEmpty()
                error(message.ifBlank { "HTTP ${resp.code} en $url" })
            }
            return body
        }
    }
}
