package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.Folds
import com.isycat.compose.ditto.PanelPlaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * How the window of one kind of document is laid out: where its panels and its tools stand, and what is folded. All documents
 * of that kind share it. The host keeps the places of the panels for the next run, and [keepIn] the rest.
 */
@Stable
class KeptLayout(
    name: String,
    private val foldedAtFirst: Set<String> = emptySet(),
    private val placesFrom: (first: String?) -> PanelPlaces,
) {
    private val key = "layout.$name"
    private val cubeKey = "$key.cube"
    private var keeping: Job? = null

    /**
     * Where the panels stood before the host kept them. What it kept holds over this as long as this stays the same, so it
     * is only dropped when the panels are put back.
     */
    private var older: String? by mutableStateOf(null)

    var places: PanelPlaces by mutableStateOf(placesFrom(null))
        private set
    var bar: BarPlace by mutableStateOf(BarPlace())
        private set
    var folds: Folds by mutableStateOf(Folds(foldedAtFirst))
        private set

    /** Where the view cube stands, over whichever view is the 3D one. */
    var cube: CubePlace by mutableStateOf(CUBE_AT_FIRST)

    /** Puts everything back where it was at first. */
    fun reset() {
        older = null
        places = placesFrom(null)
        bar = BarPlace()
        folds = Folds(foldedAtFirst)
        cube = CUBE_AT_FIRST
    }

    /** What is kept of it here, as text: the bar, the folded sections, and then where the panels stood once. */
    var saved: String
        get() = listOf(bar.saved, folds.folded.joinToString(BETWEEN_FOLDS), older).filterNotNull().joinToString("\n")
        set(text) {
            val parts = text.split("\n", limit = SAVED_PARTS)
            if (parts.size < SAVED_PARTS - 1) return
            bar = BarPlace(parts[0])
            folds = Folds(parts[1].split(BETWEEN_FOLDS).filterTo(HashSet()) { it.isNotEmpty() })
            older = parts.getOrNull(2)
            places = placesFrom(older)
        }

    /** Takes what was kept from the last run, and keeps every change from now on, in the background. */
    fun keepIn(read: (key: String) -> String?, write: (key: String, text: String) -> Unit) {
        read(key)?.let { saved = it }
        read(cubeKey)?.let { name -> cube = CubePlace.entries.firstOrNull { it.name == name } ?: CUBE_AT_FIRST }
        keeping?.cancel()
        keeping = CoroutineScope(Dispatchers.Default).launch {
            launch { snapshotFlow { cube }.drop(1).conflate().collect { write(cubeKey, it.name) } }
            snapshotFlow { saved }.drop(1).conflate().collect { write(key, it) }
        }
    }

    private companion object {
        val CUBE_AT_FIRST = CubePlace.TopRight
        const val SAVED_PARTS = 3
        const val BETWEEN_FOLDS = "\t"
    }
}
