package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.compose.ditto.pressable
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

private const val PERCENT = 100.0
private const val LEAST_STRENGTH = 5.0

/** An arrow both ways that no system draws as a coloured picture. */
private const val BOTH_WAYS = "\u27F7"

private val WEIGHT_PRESETS = listOf(0, 25, 50, 75, 100)

/** The colours of the weights on the model, from none to all. */
private val WEIGHT_COLOURS =
    listOf(Color(0xFF2B52FF), Color(0xFF22C7D6), Color(0xFF35D04F), Color(0xFFF3E02C), Color(0xFFEF3A2B))

/** The brush that paints the weights of [bone], under the name of the bone, and of its mirrored one where both are painted. */
internal fun weightBrushPanel(doc: Ditto3dDocument, bone: SkeletonBoneItem, boneIndex: Int): PanelSpec {
    val mirrored = if (doc.weightBrush.xMirror) Ditto3dRigBoneOps.findMirrorBone(doc.skeletonBones, boneIndex) else null
    val title = if (mirrored == null) bone.name else "${bone.name} $BOTH_WAYS ${mirrored.name}"
    return workspacePanel(PanelKey.WeightBrush, title, Icons.Paint) { WeightBrushRows(doc, boneIndex) }
}

@Composable
private fun WeightBrushRows(doc: Ditto3dDocument, boneIndex: Int) {
    val brush = doc.weightBrush
    val length = doc.sceneLength()
    fun update(change: WeightBrushState.() -> WeightBrushState) {
        doc.weightBrush = doc.weightBrush.change()
    }
    ActiveBoneRow(doc, boneIndex)
    HintedRow(
        Ditto3dStrings.weightLabelOp(),
        Ditto3dStrings.weightOpTip(),
        listOf(KeyHint(listOf("Ctrl"), Ditto3dStrings.weightHoldSubtract())),
    ) {
        SegmentedChoice(
            choices = WeightBrushOp.entries.map {
                Choice(it, shortWeightOpLabel(it), tip = weightOpLabel(it))
            },
            chosen = brush.op,
            onChoose = { op -> update { copy(op = op) } },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    PercentRow(Ditto3dStrings.weightLabelWeight(), Ditto3dStrings.weightWeightTip(), brush.targetWeight, least = 0.0) { weight ->
        update { copy(targetWeight = weight) }
    }
    PropertyRow("") {
        WeightScale(onChoose = { weight -> update { copy(targetWeight = weight) } }, Modifier.weight(1f))
    }
    LengthRow(
        Ditto3dStrings.brushRadius(),
        Ditto3dStrings.weightRadiusTip(),
        brush.radius,
        { radius -> update { copy(radius = radius) } },
        MIN_BRUSH_RADIUS..MAX_PAINT_RADIUS,
        length,
    )
    PercentRow(Ditto3dStrings.brushStrength(), Ditto3dStrings.weightStrengthTip(), brush.strength, LEAST_STRENGTH) { strength ->
        update { copy(strength = strength) }
    }
    Tooltip(Ditto3dStrings.weightAutoNormalizeTip()) {
        SwitchRow(Ditto3dStrings.weightLabelAutoNormalize(), brush.autoNormalize, { on -> update { copy(autoNormalize = on) } })
    }
    Tooltip(Ditto3dStrings.weightXMirrorTip()) {
        SwitchRow(Ditto3dStrings.weightLabelXMirror(), brush.xMirror, { on -> update { copy(xMirror = on) } })
    }
}

@Composable
private fun PercentRow(name: String, tip: String, share: Float, least: Double, onSet: (Float) -> Unit) {
    fun set(shown: Double) = onSet((shown / PERCENT).toFloat())
    PropertyRow(name, tip = tip) {
        NumberField(
            value = share * PERCENT,
            onSet = { set(it) },
            name = name,
            modifier = Modifier.weight(1f),
            unit = Measure.Percent,
            onLive = { set(it) },
            limits = Limits(least, PERCENT),
            decimals = 0,
        )
    }
}

/** The colour of every weight on the model. A press on one of the numbers under it paints that weight. */
@Composable
private fun WeightScale(onChoose: (Float) -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(Brush.horizontalGradient(WEIGHT_COLOURS), RoundedCornerShape(3.dp)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (percent in WEIGHT_PRESETS) {
                Text(
                    text = "$percent%",
                    modifier = Modifier.pressable(RoundedCornerShape(3.dp)) { onChoose((percent / PERCENT).toFloat()) },
                    style = Ditto.type.caption,
                    color = Ditto.quietInk,
                )
            }
        }
    }
}

/** The four stand side by side in the narrow panel, so each is one short word. */
private fun shortWeightOpLabel(op: WeightBrushOp): String = when (op) {
    WeightBrushOp.Add -> Ditto3dStrings.weightOpShortAdd()
    WeightBrushOp.Subtract -> Ditto3dStrings.weightOpShortSubtract()
    WeightBrushOp.Set -> Ditto3dStrings.weightOpShortMix()
    WeightBrushOp.Smooth -> Ditto3dStrings.weightOpShortSmooth()
}

internal fun weightOpLabel(op: WeightBrushOp): String = if (op == WeightBrushOp.Set) Ditto3dStrings.weightOpMix() else op.localizedLabel()
