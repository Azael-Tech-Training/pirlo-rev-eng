package com.alacranium.streaminglab.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alacranium.streaminglab.BuildConfig
import com.alacranium.streaminglab.data.EventItem
import com.alacranium.streaminglab.data.EventOption
import com.alacranium.streaminglab.data.HomePayload
import com.alacranium.streaminglab.data.PlaybackRequest
import com.alacranium.streaminglab.data.StreamingLabRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TvTab(val label: String) {
    HOME("Inicio"),
    AGENDA("Agenda"),
    SETTINGS("Ajustes")
}

data class TvUiState(
    val activeTab: TvTab = TvTab.HOME,
    val serverUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    val loading: Boolean = true,
    val error: String? = null,
    val home: HomePayload? = null,
    val selectedEvent: EventItem? = null,
    val playback: PlaybackRequest? = null,
    val tuningMessage: String? = null,
    val actionError: String? = null
)

class StreamingLabViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("streaming_lab_tv_prefs", Context.MODE_PRIVATE)
    private val repo = StreamingLabRepository()

    private val _state = MutableStateFlow(
        TvUiState(
            serverUrl = prefs.getString("server_url", BuildConfig.DEFAULT_SERVER_URL)
                ?.ifBlank { BuildConfig.DEFAULT_SERVER_URL }
                ?: BuildConfig.DEFAULT_SERVER_URL
        )
    )
    val state: StateFlow<TvUiState> = _state.asStateFlow()

    init {
        refreshHome()
    }

    fun selectTab(tab: TvTab) {
        _state.update { it.copy(activeTab = tab, selectedEvent = null, actionError = null) }
    }

    fun setServerUrl(url: String) {
        val clean = url.trim().trimEnd('/').ifBlank { BuildConfig.DEFAULT_SERVER_URL }
        prefs.edit().putString("server_url", clean).apply()
        _state.update { it.copy(serverUrl = clean, selectedEvent = null, actionError = null) }
        refreshHome()
    }

    fun refreshHome() {
        val serverUrl = _state.value.serverUrl
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, actionError = null) }
            runCatching { repo.loadHome(serverUrl) }
                .onSuccess { payload ->
                    _state.update { it.copy(loading = false, home = payload, error = null) }
                }
                .onFailure { err ->
                    val message = err.message ?: "No se pudo conectar con Streaming Lab."
                    _state.update { current ->
                        if (current.home == null) {
                            current.copy(loading = false, error = message)
                        } else {
                            current.copy(loading = false, actionError = "No se pudo actualizar: $message")
                        }
                    }
                }
        }
    }

    fun openEvent(event: EventItem) {
        _state.update { it.copy(selectedEvent = event, actionError = null) }
    }

    fun closeEvent() {
        _state.update { it.copy(selectedEvent = null, actionError = null) }
    }

    fun playOption(event: EventItem, option: EventOption) {
        val serverUrl = _state.value.serverUrl
        viewModelScope.launch {
            _state.update {
                it.copy(
                    tuningMessage = "Resolviendo ${option.displayLabel()}...",
                    actionError = null
                )
            }
            runCatching { repo.resolve(serverUrl, option.url) }
                .onSuccess { resolved ->
                    _state.update {
                        it.copy(
                            tuningMessage = null,
                            actionError = null,
                            playback = PlaybackRequest(
                                eventTitle = event.title,
                                signalLabel = option.displayLabel(),
                                optionUrl = option.url,
                                serverUrl = serverUrl,
                                resolved = resolved
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            tuningMessage = null,
                            actionError = "No se pudo abrir ${option.displayLabel()}: ${err.message ?: "error desconocido"}"
                        )
                    }
                }
        }
    }

    fun closePlayer() {
        _state.update { it.copy(playback = null, tuningMessage = null) }
    }
}
