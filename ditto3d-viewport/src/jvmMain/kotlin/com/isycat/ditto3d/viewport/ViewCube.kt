package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.ViewPreset
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

/**
 * Interactive top-right View Cube widget for snapping to orthographic/studio camera presets.
 */
@Composable
fun ViewCube(onSnap: (ViewPreset) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(6.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.panel.copy(alpha = 0.88f))
            .border(1.dp, colors.border, shape)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        CubeFaceButton("T", onClick = { onSnap(ViewPreset.Top) })
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            CubeFaceButton("L", onClick = { onSnap(ViewPreset.Left) })
            CubeFaceButton("F", onClick = { onSnap(ViewPreset.Front) })
            CubeFaceButton("R", onClick = { onSnap(ViewPreset.Right) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            CubeFaceButton("B", onClick = { onSnap(ViewPreset.Bottom) })
            CubeFaceButton("I", onClick = { onSnap(ViewPreset.Iso) })
        }
        BasicText(
            text = "XYZ",
            style = type.small.copy(color = colors.textMuted),
        )
    }
}

@Composable
private fun CubeFaceButton(label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.border, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = label, style = type.small.copy(color = colors.text))
    }
}
