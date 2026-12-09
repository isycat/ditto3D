package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.tan
import org.jetbrains.skia.Image as SkiaImage

/**
 * Interactive hardware GPU 3D viewport composable consuming coalesced [viewportPointerSteps]:
 * - 1:1 device-pixel Canvas draw (never stretches aspect ratio when panes resize)
 * - Screen-constant 3D transform handles (`ViewportHandles`)
 * - Borderless top-center `HeadsUpOverlay` + flash-fade `Pulse`
 * - Top-right `ViewCube` & bottom-right `ViewportViewMenu` matching dittoCAD
 * - Right-click context menu (`contextMenuItems`)
 */
@Composable
fun Ditto3dViewport(
    frameBitmap: ImageBitmap?,
    camera: OrbitCamera,
    headsUpText: String = "",
    interactions: ViewportInteractions,
    modifier: Modifier = Modifier,
    headsUpNote: String? = null,
    announcement: HeadsUpAnnouncement? = null,
    onAnnouncementEnded: (HeadsUpAnnouncement) -> Unit = {},
    gizmoMode: GizmoMode = GizmoMode.Select,
    gizmoOrigin: Vec3? = null,
    gizmoLitPart: GizmoPartId? = null,
    viewMenu: ViewMenuActions? = null,
    contextMenuItems: (() -> List<MenuItem>)? = null,
) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    var contextMenuPos by remember { mutableStateOf<Offset?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.window),
    ) {
        val widthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }
        val heightPx = with(density) { maxHeight.toPx().toInt().coerceAtLeast(1) }
        interactions.onViewportResize(widthPx, heightPx)

        val invW = 1f / widthPx.toFloat()
        val invH = 1f / heightPx.toFloat()

        val stepHandler = remember(camera, widthPx, heightPx, interactions) {
            { step: PointerFrameStep ->
                if (step.wheelDeltaY != 0f) {
                    val zoomFactor = if (step.wheelDeltaY > 0f) ZOOM_OUT_FACTOR else ZOOM_IN_FACTOR
                    val zoomAt = interactions.onZoomAt
                    if (zoomAt != null) {
                        zoomAt(zoomFactor, step.x * invW, step.y * invH)
                    } else {
                        interactions.onZoom(zoomFactor)
                    }
                }
                val isMiddle = (step.buttons and PointerSteps.MIDDLE) != 0
                val isAltPrimary = step.alt && (step.buttons and PointerSteps.PRIMARY) != 0
                val isSecondary = (step.buttons and PointerSteps.SECONDARY) != 0
                val isPrimaryDrag = !step.alt && (step.buttons and PointerSteps.PRIMARY) != 0
                when {
                    isMiddle || isAltPrimary || isSecondary -> {
                        if (step.shift) {
                            val worldH = 2f * camera.distance * tan(camera.fovDegrees * HALF * DEG_TO_RAD)
                            val panScale = worldH * invH
                            interactions.onPan(-step.deltaX * panScale, step.deltaY * panScale)
                        } else {
                            val orbitRadPerPx = PI.toFloat() * invH
                            interactions.onOrbit(-step.deltaX * orbitRadPerPx, step.deltaY * orbitRadPerPx)
                        }
                    }
                    isPrimaryDrag -> interactions.onPrimaryDrag(
                        ViewportDragEvent(
                            normX = step.x * invW,
                            normY = step.y * invH,
                            dxPx = step.deltaX,
                            dyPx = step.deltaY,
                            shift = step.shift,
                            ctrl = step.control,
                        ),
                    )
                    step.buttons == 0 -> interactions.onHover(step.x * invW, step.y * invH)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .viewportPointerSteps(
                    onStep = stepHandler,
                    onPrimaryClick = { px, py, shift ->
                        contextMenuPos = null
                        interactions.onPrimaryPick(px * invW, py * invH, shift)
                    },
                    onSecondaryClick = { px, py ->
                        interactions.onSecondaryClick(px, py)
                        if (contextMenuItems != null) {
                            contextMenuPos = Offset(px, py)
                        }
                    },
                    onPrimaryPress = { info ->
                        contextMenuPos = null
                        interactions.onPrimaryPress(info.x * invW, info.y * invH, info.shift, info.ctrl, info.alt)
                    },
                    onPrimaryRelease = { px, py, wasDrag, _ ->
                        interactions.onPrimaryRelease(px * invW, py * invH, wasDrag)
                    },
                    onExit = interactions.onHoverExit,
                ),
        ) {
            // Exact 1:1 device-pixel draw: never stretches the aspect ratio while panes resize.
            Canvas(Modifier.fillMaxSize()) {
                if (frameBitmap != null) {
                    drawImage(frameBitmap)
                }
            }

            ViewportHandles.Overlay(
                mode = gizmoMode,
                origin = gizmoOrigin,
                camera = camera,
                litPart = gizmoLitPart,
                modifier = Modifier.fillMaxSize(),
            )

            HeadsUpOverlay(
                liveReadout = headsUpText.takeIf { it.isNotBlank() },
                liveNote = headsUpNote,
                announcement = announcement,
                onAnnouncementEnded = onAnnouncementEnded,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            )

            ViewCube(
                camera = camera,
                onLookFrom = interactions.onLookFrom,
                onSpinQuarter = interactions.onSpinQuarter,
                onDragOrbit = { dx, dy ->
                    val orbitRadPerPx = PI.toFloat() * invH
                    interactions.onOrbit(-dx * orbitRadPerPx, dy * orbitRadPerPx)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            )

            if (viewMenu != null) {
                ViewportViewMenu(
                    actions = viewMenu,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                )
            }

            val menuAt = contextMenuPos
            if (menuAt != null && contextMenuItems != null) {
                Box(Modifier.offset { IntOffset(menuAt.x.roundToInt(), menuAt.y.roundToInt()) }) {
                    PopupMenu(
                        onDismiss = { contextMenuPos = null },
                        items = contextMenuItems(),
                    )
                }
            }
        }
    }
}

fun IntArray.toViewportImageBitmap(width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(width * height * BYTES_PER_PIXEL)
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    for (argb in this) {
        buffer.putInt(argb)
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private const val BYTES_PER_PIXEL = 4
private const val HALF = 0.5f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val ZOOM_IN_FACTOR = 0.88f
private const val ZOOM_OUT_FACTOR = 1.14f
