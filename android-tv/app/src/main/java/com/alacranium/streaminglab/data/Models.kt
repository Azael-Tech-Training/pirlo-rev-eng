package com.alacranium.streaminglab.data

data class EventOption(
    val label: String,
    val url: String,
    val kind: String
) {
    val isHd: Boolean get() = kind.equals("hd", ignoreCase = true)

    fun displayLabel(): String = if (isHd) "$label HD" else label
}

data class EventItem(
    val title: String,
    val time: String,
    val league: String,
    val options: List<EventOption>
)

data class LeagueRail(
    val name: String,
    val slug: String,
    val events: List<EventItem>
)

data class HomePayload(
    val events: List<EventItem>,
    val rails: List<LeagueRail>,
    val featured: EventItem?,
    val optionCount: Int,
    val loadTimeMs: Long,
    val sourceLabel: String,
    val sourceUrl: String,
    val fetchedAt: String,
    val cacheHit: Boolean
)

data class ResolvedStream(
    val type: String,
    val url: String,
    val kid: String,
    val key: String,
    val hlsProxy: String
)

data class PlaybackRequest(
    val eventTitle: String,
    val signalLabel: String,
    val optionUrl: String,
    val serverUrl: String,
    val resolved: ResolvedStream
)

fun streamTypeLabel(type: String): String = when (type.lowercase()) {
    "dash" -> "DASH + ClearKey"
    "hls" -> "HLS"
    "iframe" -> "Iframe"
    "" -> "Señal"
    else -> type.uppercase()
}

fun signalKindLabel(kind: String): String = when (kind.lowercase()) {
    "hd" -> "HD"
    "stream" -> "Señal"
    "" -> "Señal"
    else -> kind.uppercase()
}
