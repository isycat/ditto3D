package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.HeadsUp
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Progress
import com.isycat.compose.ditto.Status
import com.isycat.compose.ditto.StatusBubble
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.rememberLoading
import com.isycat.ditto3d.viewport.CUBE_ROOM
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.aboveCube
import com.isycat.ditto3d.viewport.messagesTop
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val DONE_SHOWS = 4_000L
private val BAR_HEIGHT = 46.dp
private val NOTICE_WIDTH = 560.dp

/** What the program says about the last thing that was done, or tried. */
class Announcement internal constructor(val text: String, internal val kind: Kind, internal val share: Float? = null) {
    internal enum class Kind {
        /** It was done: it stands at the foot of the view for a moment, in the place of what is chosen. */
        Done,

        /** It worked, and nothing shows it: a word over the tool bar that goes by itself. */
        Brief,

        /** Something is on its way, of which [share] is done where that is known. */
        Running,

        /** It could not be done, or there is something to know. It stays until it is closed or work goes on. */
        Notice,

        Failed,
    }
}

/**
 * In the middle of the window, as the modes above are, or [betweenPanels]. Only where a panel or the view cube would cover it
 * does it move beside that.
 */
internal fun Modifier.underModes(insets: ViewportHudInsets, betweenPanels: Boolean = false) = layout { measurable, constraints ->
    val left = insets.start.roundToPx()
    val right = constraints.maxWidth - insets.end.roundToPx()
    val cube = CUBE_ROOM.roundToPx() + FLOATING_GAP.roundToPx()
    val start = if (insets.cube?.place == CubePlace.TopLeft) left + cube else left
    val end = when {
        insets.cube?.place == CubePlace.TopRight -> right - cube
        insets.button > 0.dp && insets.cube?.underBar?.button == true -> right - (insets.button + FLOATING_GAP).roundToPx()
        else -> right
    }
    val top = insets.messagesTop.roundToPx()
    val free = (end - start).coerceAtLeast(0)
    val content = measurable.measure(constraints.copy(minWidth = 0, maxWidth = free, minHeight = 0))
    val middle = if (betweenPanels) (left + right) / 2 else constraints.maxWidth / 2
    val x = (middle - content.width / 2).coerceIn(start, start + free - content.width)
    layout(constraints.maxWidth, top + content.height) { content.place(x, top) }
}

/** Waits until something else is chosen or another mode is taken. */
private suspend fun workGoesOn(doc: Ditto3dDocument) {
    snapshotFlow { with(doc.state) { listOf(selectedIds, macroMode, toolMode, editContext) } }.drop(1).first()
}

/**
 * Says what is going on, each in its own place: a drag at the top, a word over the bar, and what needs reading under the modes.
 * What was done stands in [sceneStatus].
 */
@Composable
internal fun BoxScope.Announcements(doc: Ditto3dDocument, hudInsets: ViewportHudInsets) {
    val said = doc.announcement
    val status = remember(doc) { Status() }
    LaunchedEffect(said) {
        when (said?.kind) {
            Announcement.Kind.Brief -> status.say(said.text)
            Announcement.Kind.Done -> withTimeoutOrNull(DONE_SHOWS) { workGoesOn(doc) }
            Announcement.Kind.Notice, Announcement.Kind.Failed -> workGoesOn(doc)
            Announcement.Kind.Running, null -> return@LaunchedEffect
        }
        if (doc.announcement === said) doc.announcement = null
    }
    val overBar = hudInsets.aboveCube(CubePlace.Bottom, FLOATING_PANEL_GAP + BAR_HEIGHT) - BAR_HEIGHT
    StatusBubble(status, Modifier.align(Alignment.BottomCenter).padding(bottom = overBar)) { Box(Modifier.height(BAR_HEIGHT)) }
    when {
        doc.liveHeadsUp.isNotEmpty() -> HeadsUp(doc.liveHeadsUp, Modifier.underModes(hudInsets))
        said == null || said.kind == Announcement.Kind.Done || said.kind == Announcement.Kind.Brief -> Unit
        else -> NoticeBar(
            said.text,
            Modifier.underModes(hudInsets, betweenPanels = true).widthIn(max = NOTICE_WIDTH),
            tone = when (said.kind) {
                Announcement.Kind.Failed -> Tone.Failed
                Announcement.Kind.Notice -> Tone.Warning
                Announcement.Kind.Done, Announcement.Kind.Brief, Announcement.Kind.Running -> Tone.Quiet
            },
            onClose = { doc.announcement = null }.takeUnless { said.kind == Announcement.Kind.Running },
            progress = Progress(said.share).takeIf { said.kind == Announcement.Kind.Running },
        )
    }
    if (rememberLoading(doc.isLoadingFile)) LoadingMark(Modifier.align(Alignment.Center), atOnce = true)
}

/** Says why something was not done, or what there is to know about it. It stays until it is closed or work goes on. */
internal fun SceneEditorDocument.notice(text: String) = say(text, Announcement.Kind.Notice)

/** Says that something went wrong. */
internal fun SceneEditorDocument.noticeFailure(text: String) = say(text, Announcement.Kind.Failed)

/** Says what is on its way, and how far along it is, until something else is said. */
internal fun SceneEditorDocument.announceRunning(text: String, share: Float? = null) {
    announcement = Announcement(text, Announcement.Kind.Running, share)
}

/** Says over the tool bar that something worked which shows nowhere, as a copy. */
internal fun SceneEditorDocument.announceBriefly(text: String) = say(text, Announcement.Kind.Brief)

internal fun SceneEditorDocument.say(text: String, kind: Announcement.Kind) {
    if (text.isNotBlank()) announcement = Announcement(text, kind)
}
