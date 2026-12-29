package app.farman

import android.app.Application
import app.farman.assistant.Phase

class FarmanApplication : Application() {
    private val lazyGraph = lazy { AppGraph.create(this) }
    val graph: AppGraph by lazyGraph

    /** The speech model takes some 50 MB; give it back when Android needs memory and nobody is using the app. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < TRIM_MEMORY_BACKGROUND || !lazyGraph.isInitialized()) return
        if (graph.assistant.state.value.phase == Phase.Idle) graph.speech.release()
    }
}
