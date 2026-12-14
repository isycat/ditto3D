package com.isycat.ditto3d.viewport

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

/**
 * Significant action flashed at the heads-up place (matching dittoCAD's `Announcement` / `Pulse`).
 * Each announcement carries a monotonic [serial] so repeating the same action pulses again.
 */
data class HeadsUpAnnouncement(val text: String, val serial: Long)

object HeadsUpDefaults {
    const val PULSE_MILLIS: Long = 1_500L
    const val PER_CHAR_MILLIS: Long = 40L
    const val SHORT_NAME: Int = 20
    const val FADE_MILLIS: Int = 300
}

/**
 * Clean, borderless top-center Heads-Up readout matching dittoCAD's `HeadsUp` + `Pulse`:
 * - Active drag/interaction value appears large with subtle dark halo shadow, ZERO pill boxes
 * - Significant actions (e.g. "Voxel Remesh", "Subdivide", "Mesh Edit", "Sculpt") flash and fade
 *   out smoothly (`1500 ms + 40 ms/char`, `300 ms` fade) and disappear completely when idle.
 */
@Composable
fun HeadsUpOverlay(
    liveReadout: String?,
    liveNote: String? = null,
    announcement: HeadsUpAnnouncement? = null,
    onAnnouncementEnded: (HeadsUpAnnouncement) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val halo = remember(colors.window) { Shadow(color = colors.window, offset = Offset.Zero, blurRadius = HALO_BLUR_PX) }
    val headlineStyle = remember(type, colors, halo) {
        type.title.copy(
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = colors.accent,
            shadow = halo,
        )
    }
    val noteStyle = remember(type, colors, halo) {
        type.small.copy(
            color = colors.textSecondary,
            shadow = halo,
        )
    }

    if (!liveReadout.isNullOrBlank()) {
        Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(text = liveReadout, style = headlineStyle)
            if (!liveNote.isNullOrBlank()) {
                BasicText(text = liveNote, style = noteStyle)
            }
        }
        return
    }

    if (announcement != null && announcement.text.isNotBlank()) {
        val alphaAnim = remember(announcement) { Animatable(1f) }
        LaunchedEffect(announcement) {
            val holdMs = PULSE_MILLIS + PER_CHAR_MILLIS * (announcement.text.length - SHORT_NAME).coerceAtLeast(0)
            delay(holdMs)
            alphaAnim.animateTo(0f, tween(FADE_MILLIS))
            onAnnouncementEnded(announcement)
        }
        BasicText(
            text = announcement.text,
            style = headlineStyle,
            modifier = modifier.alpha(alphaAnim.value),
        )
    }
}

private const val HALO_BLUR_PX = 8f
private const val PULSE_MILLIS = 1_500L
private const val PER_CHAR_MILLIS = 40L
private const val SHORT_NAME = 20
private const val FADE_MILLIS = 300
