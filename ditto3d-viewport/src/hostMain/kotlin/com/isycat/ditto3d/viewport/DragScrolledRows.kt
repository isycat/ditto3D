package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Ditto

/** The rows of a panel that scrolls, which a pen or the left button drags up and down. */
@Composable
fun DragScrolledRows(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().dragsScroll(), Arrangement.spacedBy(Ditto.sizes.gap), content = content)
