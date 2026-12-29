package app.farman.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SpeechEngine {
    val state: StateFlow<EngineState>

    /** Unpacks and loads the model. Safe to call repeatedly; the result shows in [state]. */
    suspend fun prepare()

    /**
     * Records from the microphone and recognises until the speaker finishes, [stop] is called, or the time limit.
     * Emits any number of [SpeechEvent.Level] / [SpeechEvent.Partial], then exactly one [SpeechEvent.Final] or
     * [SpeechEvent.Error], then completes. Cancelling the collection releases the microphone.
     * Needs RECORD_AUDIO; without it emits an Error of kind PERMISSION.
     * [hints] are words likely to be said (contact names, device names); the recogniser is biased towards them.
     */
    fun listen(hints: List<String> = emptyList()): Flow<SpeechEvent>

    /** Ends the current recording; the text so far is finalised. */
    fun stop()

    fun release()
}

sealed interface EngineState {
    data object NotLoaded : EngineState
    data object Loading : EngineState
    data object Ready : EngineState
    data class Failed(val message: String) : EngineState
}

sealed interface SpeechEvent {
    /** 0..1, for the microphone animation. */
    data class Level(val value: Float) : SpeechEvent

    /** Everything heard so far; replaces the previous partial. */
    data class Partial(val text: String) : SpeechEvent
    data class Final(val text: String) : SpeechEvent
    data class Error(val kind: SpeechError, val message: String) : SpeechEvent
}

enum class SpeechError { PERMISSION, MICROPHONE, ENGINE, NOTHING_HEARD }
