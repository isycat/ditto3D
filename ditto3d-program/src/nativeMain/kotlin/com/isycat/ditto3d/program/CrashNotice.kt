package com.isycat.ditto3d.program

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Tone
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.crash.Crashes
import toolkit.files.FilePath
import toolkit.shell.Outside

/** The newest crash report that this launch found, until the person dismisses it. */
private object LastCrash {
    var report: FilePath? by mutableStateOf(Crashes.gathered().firstOrNull())
}

/** Says on the start page that the last run crashed, and shows where its report is. */
@Composable
internal fun CrashNotice() {
    val report = LastCrash.report ?: return
    NoticeBar(
        Ditto3dStrings.startCrashTitle(),
        Modifier.fillMaxWidth().padding(top = 16.dp),
        tone = Tone.Warning,
        actions = listOf(NoticeAction(Ditto3dStrings.startCrashShow()) { Outside.reveal(report) }),
        onClose = { LastCrash.report = null },
        inPanel = true,
    )
}
