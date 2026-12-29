package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the person prefers in ditto3D, as it is kept between runs. */
@Serializable
data class SavedPreferences(
    val viewport: ViewportPreferencesState = ViewportPreferencesState(),
    val pen: PenTabletPreferences = PenTabletPreferences(),
    val brushGesture: BrushGesturePreferences = BrushGesturePreferences(),
    val accessibility: AccessibilityPreferencesState = AccessibilityPreferencesState(),
    /** The brushes on the Sculpt bar, by name. Null while they are the usual ones. */
    val pinnedBrushes: List<String>? = null,
) {
    fun toText(): String = codec.encodeToString(serializer(), this)

    companion object {
        private val codec = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        /** What [text] holds, or null where it can't be read. */
        fun fromText(text: String): SavedPreferences? = try {
            codec.decodeFromString(serializer(), text).let { it.copy(viewport = it.viewport.withOldWireframe()) }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
