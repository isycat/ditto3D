package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.pressable

private val MENU_TAB_SHAPE = RoundedCornerShape(8.dp)

/** A menu of the bar at the top of the view: [label] with an arrow, or its [icon] alone where the bar has no room for words. */
@Composable
fun FlatMenuTab(label: String, open: Boolean, onClick: () -> Unit, icon: ImageVector? = null, showLabel: Boolean = true) {
    if (!showLabel && icon != null) {
        IconButton(icon, label, onClick, on = open, opensMenu = true)
        return
    }
    val colors = Ditto.colors
    val ink = if (open) colors.onPrimaryContainer else colors.onSurfaceVariant
    Row(
        modifier = Modifier
            .height(Ditto.sizes.control)
            .pressable(MENU_TAB_SHAPE, ground = if (open) colors.primaryContainer else Color.Transparent, onClick = onClick)
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, size = Ditto.sizes.smallIcon, tint = ink)
        Text(label, style = Ditto.type.label, color = ink)
        Icon(DittoIcons.KeyboardArrowDown, null, size = Ditto.sizes.smallIcon, tint = ink)
    }
}
