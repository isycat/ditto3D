package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.SubSection
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val SCALE_STEP = 0.05
private const val UNLOCKED_ALPHA = 0.4f

/** Headed by the active object itself, and its place, turn and size if it is a mesh or a skeleton. */
internal fun transformPanel(doc: SceneEditorDocument, active: SceneObjectInfo): PanelSpec = workspacePanel(
    key = PanelKey.Transform,
    title = active.name,
    icon = hierarchyKindIcon(active.kind),
    actions = { LockButton(active) { doc.toggleLock(active.id) } },
    onRename = { doc.renameObject(active.id, it) },
    empty = !active.isMovable,
) { if (active.isMovable) TransformRows(doc, active) }

/** Faint while [thing] is not locked. */
@Composable
private fun LockButton(thing: SceneObjectInfo, onToggle: () -> Unit) = IconButton(
    icon = DittoIcons.Lock,
    name = if (thing.locked) Ditto3dStrings.actionUnlock() else Ditto3dStrings.actionLock(),
    onClick = onToggle,
    modifier = Modifier.alpha(if (thing.locked) 1f else UNLOCKED_ALPHA),
    tint = if (thing.locked) Ditto.colors.primary else Color.Unspecified,
)

@Composable
private fun TransformRows(doc: SceneEditorDocument, active: SceneObjectInfo) {
    val steps = remember(active.id) { LiveSteps() }
    val length = doc.sceneLength()
    val objects = doc.transformed

    // A locked object alone still shows its numbers, and says why they stay when one of them is set.
    fun set(to: SceneEditorDocument.(List<Long>, Any?, (Vec3) -> Vec3) -> Unit): (Any, (Vec3) -> Vec3) -> Unit = { step, change ->
        if (!active.locked || objects.size > 1 || !doc.refusesEdits(active)) doc.to(objects.map { it.id }, step, change)
    }
    TransformField(
        name = Ditto3dStrings.inspectorFieldLocation(),
        values = objects.map { it.location },
        steps = steps,
        reading = length.reading,
        onSet = set(SceneEditorDocument::translateTo),
    )
    TransformField(
        name = Ditto3dStrings.inspectorFieldRotation(),
        values = objects.map { it.rotationDeg },
        steps = steps,
        reading = Reading.Degrees,
        onSet = set(SceneEditorDocument::rotateTo),
    )
    TransformField(
        name = Ditto3dStrings.inspectorFieldScale(),
        values = objects.map { it.scale },
        steps = steps,
        reading = Reading.Plain,
        step = SCALE_STEP,
        onSet = set(SceneEditorDocument::scaleTo),
    )
    if (active.isMesh) BackFaceRows(doc, active)
}

/** A switch for the only material, or one for each. */
@Composable
private fun BackFaceRows(doc: SceneEditorDocument, active: SceneObjectInfo) {
    fun set(slot: Int, on: Boolean) = doc.setHidesBacks(active.id, slot, on)
    val materials = active.materials
    if (materials.size < 2) {
        SwitchRow(Ditto3dStrings.actionHideBackFaces(), materials.any { it.hidesBacks }, { set(0, it) })
        return
    }
    SubSection(Ditto3dStrings.actionHideBackFaces(), Ditto3dActionIcons.domainFace) {
        materials.forEachIndexed { slot, material ->
            val name = material.name.ifBlank { Ditto3dStrings.inspectorMaterialNumber(slot + 1) }
            SwitchRow(name, material.hidesBacks, { set(slot, it) })
        }
    }
}

/** Three numbers of the selected objects, each of which reads Mixed where they differ in it, and sets all of them. A drag of one of them, or what is typed in it, is one undo step. */
@Composable
private fun TransformField(
    name: String,
    values: List<Vec3>,
    steps: LiveSteps,
    reading: Reading,
    step: Double = reading.step,
    onSet: (step: Any, change: (Vec3) -> Vec3) -> Unit,
) {
    fun part(of: (Vec3) -> Float, with: Vec3.(Float) -> Vec3): Part {
        fun set(shown: Double, undoStep: Any) = reading.kept(shown).let { number -> onSet(undoStep) { it.with(number) } }
        val number = values.map { reading.shown(of(it)) }.distinct().singleOrNull()
        return Part(number, onSet = { set(it, steps.kept()) }, onLive = { set(it, steps.live()) })
    }
    AxisField(
        name = name,
        x = part(Vec3::x) { copy(x = it) },
        y = part(Vec3::y) { copy(y = it) },
        z = part(Vec3::z) { copy(z = it) },
        unit = reading.unit,
        step = step,
        decimals = reading.decimals,
    )
}
