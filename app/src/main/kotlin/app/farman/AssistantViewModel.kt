package app.farman

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farman.data.Settings
import app.farman.data.SettingsStore
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Screen state that survives rotation. Nothing here is written to saved state. */
class AssistantViewModel(private val graph: AppGraph) : ViewModel() {
    val assistant = graph.assistant

    /** Text being typed; memory only, because it may be a private message. */
    var draft by mutableStateOf("")

    private val store: SettingsStore = graph.settings

    /** Null until read from disk. */
    val settings: StateFlow<Settings?> = store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _listenRequests = Channel<Boolean>(Channel.CONFLATED)

    /** Requests from the tile, the widget and so on, each delivered once; true if surely made by the user. */
    val listenRequests = _listenRequests.receiveAsFlow()

    fun requestListening(byUser: Boolean) {
        _listenRequests.trySend(byUser)
    }

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { store.update(transform) }
    }

    /** Loads the speech model early, so that the first tap can listen at once. */
    fun warmUp() {
        viewModelScope.launch { graph.speech.prepare() }
    }

    fun setVisible(visible: Boolean) = if (visible) graph.shown(this) else graph.hidden(this)

    override fun onCleared() = graph.closed(this)
}
