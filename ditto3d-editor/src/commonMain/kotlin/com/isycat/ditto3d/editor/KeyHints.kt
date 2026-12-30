package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Keycaps
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.ditto3d.core.BrushGestureAxis
import com.isycat.ditto3d.core.BrushGestureTrigger
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.keys.KeyDeclaration
import toolkit.ui.keyCaps

private val WIDEST_TIP = 480.dp

/** Keys held together, and what they do. Keys are only ever shown as keycaps, never written into a text. */
internal class KeyHint(val keys: List<String>, val does: String)

/** The key of [declaration] as the person has set it, or null where they took it away. */
internal fun shownKeys(declaration: KeyDeclaration): String? {
    val keymap = Ditto3dHostHooks.keymap ?: return Ditto3dKeys.formatShortcut(declaration)
    return keymap.label(declaration)?.ifEmpty { null }
}

/** [shownKeys], one mark for each key. */
internal fun keyMarks(declaration: KeyDeclaration): List<String> = shownKeys(declaration)?.let(::keyCaps).orEmpty()

/** A [PropertyRow] whose tooltip says [tip], with the keys of [hints] in lines under it. */
@Composable
internal fun HintedRow(
    name: String,
    tip: String,
    hints: List<KeyHint>,
    changed: String? = null,
    onBack: () -> Unit = {},
    value: @Composable RowScope.() -> Unit,
) {
    if (hints.isEmpty()) {
        PropertyRow(name, tip = tip, changed = changed, onBack = onBack, value = value)
    } else {
        Tooltip(tip = { HintedTip(tip, hints) }) { PropertyRow(name, changed = changed, onBack = onBack, value = value) }
    }
}

@Composable
private fun HintedTip(tip: String, hints: List<KeyHint>) {
    Column(Modifier.widthIn(max = WIDEST_TIP), Arrangement.spacedBy(5.dp)) {
        Text(tip, style = Ditto.type.small, lines = Int.MAX_VALUE)
        hints.forEach { KeyHintLine(it) }
    }
}

/** The keys of [hint] with what they do after them. */
@Composable
internal fun KeyHintLine(hint: KeyHint) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Keycaps(hint.keys)
        Text(hint.does, style = Ditto.type.small)
    }
}

/** What changes the radius of a brush without its field. */
internal fun brushRadiusHints(): List<KeyHint> {
    val gesture = Ditto3dPreferencesPages.brushGesturePrefs
    val drags = gesture.enabled && BrushGestureAxis.Radius in listOf(gesture.horizontalAxis, gesture.verticalAxis)
    return listOfNotNull(
        KeyHint(listOf("["), Ditto3dStrings.brushRadiusSmaller()),
        KeyHint(listOf("]"), Ditto3dStrings.brushRadiusLarger()),
        if (drags) KeyHint(gesture.trigger.keys(), gesture.trigger.movement()) else null,
    )
}

/** The keys held for the gesture. */
internal fun BrushGestureTrigger.keys(): List<String> = when (this) {
    BrushGestureTrigger.CtrlAltDrag -> listOf("Ctrl", "Alt")
    BrushGestureTrigger.CtrlRightDrag -> listOf("Ctrl")
    BrushGestureTrigger.AltRightDrag -> listOf("Alt")
    BrushGestureTrigger.ShiftRightDrag -> listOf("Shift")
}

/** What the pointer does while [keys] are held. */
internal fun BrushGestureTrigger.movement(): String =
    if (this == BrushGestureTrigger.CtrlAltDrag) Ditto3dStrings.prefGestureDrag() else Ditto3dStrings.prefGestureRightDrag()
