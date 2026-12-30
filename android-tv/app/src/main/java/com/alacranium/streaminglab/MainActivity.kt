package com.alacranium.streaminglab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.alacranium.streaminglab.ui.StreamingLabTvRoot
import com.alacranium.streaminglab.ui.StreamingLabViewModel
import com.alacranium.streaminglab.ui.TvTab

class MainActivity : ComponentActivity() {
    private val vm: StreamingLabViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by vm.state.collectAsState()

            BackHandler(enabled = state.playback != null || state.selectedEvent != null || state.activeTab != TvTab.HOME) {
                when {
                    state.playback != null -> vm.closePlayer()
                    state.selectedEvent != null -> vm.closeEvent()
                    state.activeTab != TvTab.HOME -> vm.selectTab(TvTab.HOME)
                }
            }

            StreamingLabTvRoot(
                state = state,
                onSelectTab = vm::selectTab,
                onRefresh = vm::refreshHome,
                onOpenEvent = vm::openEvent,
                onCloseEvent = vm::closeEvent,
                onPlayOption = vm::playOption,
                onClosePlayer = vm::closePlayer,
                onChangeServerUrl = vm::setServerUrl
            )
        }
    }
}
