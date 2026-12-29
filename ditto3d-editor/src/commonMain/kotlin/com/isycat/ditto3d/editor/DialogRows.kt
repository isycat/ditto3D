package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text

/** How wide the names of a dialog's rows stand. */
internal val DIALOG_LABELS = 128.dp
private const val HELP_LINES = 3

/** A row of a dialog, with what it means under its value. */
@Composable
internal fun HelpedRow(name: String, help: String, value: @Composable RowScope.() -> Unit) {
    PropertyRow(name, value = value)
    val start = if (Ditto.touch) 0.dp else DIALOG_LABELS
    Text(help, Modifier.padding(start = start, bottom = 4.dp), Ditto.type.caption, Ditto.colors.onSurfaceVariant, lines = HELP_LINES)
}
