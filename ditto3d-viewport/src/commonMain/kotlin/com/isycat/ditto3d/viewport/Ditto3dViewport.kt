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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.wheelZoomFactor
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

private data class MarqueeBox(val startX: Float, val startY: Float, val endX: Float, val endY: Float)

private data class CircleOverlay(val x: Float, val y: Float, val radiusPx: Float)

private enum class ActiveDragKind { NONE, ORBIT, PAN, PRIMARY_TOOL, BRUSH_ADJUST, MARQUEE, CIRCLE_SELECT, LASSO_SELECT }

private class ViewportDragSession {
    var kind: ActiveDragKind = ActiveDragKind.NONE
    var startX: Float = 0f
    var startY: Float = 0f
    val lassoPoints: ArrayList<Offset> = ArrayList()
}

private class OverlaySetters(
    val brushSelectRadiusPx: Float,
    val setMarquee: (MarqueeBox?) -> Unit,
    val setCircle: (CircleOverlay?) -> Unit,
    val bumpLasso: () -> Unit,
)

private class StepEnv(
    val cameraProvider: () -> OrbitCamera,
    val isFlying: () -> Boolean,
    val sizePx: Pair<Int, Int>,
    val leftDragMode: LeftDragMode,
    val interactions: ViewportInteractions,
    val session: ViewportDragSession,
)

/**
 * Interactive hardware GPU 3D viewport matching dittoCAD:
 * - Left-drag orbits (Object mode / Sculpt-or-Paint void), right/middle-drag pans, wheel zooms toward cursor
 * - In Edit mode (Vertex/Edge/Face): left-drag draws marquee box select, right-drag orbits, middle/Shift+right pans
 * - SpaceMouse 6-DOF flight via [LocalMotion]
 * - Subtle hover stats readout at bottom-left, borderless top-center HeadsUp, ViewCube, ViewMenu, and right-click menu
 */
data class CursorMenuOverlay(val items: List<MenuItem>, val onDismiss: () -> Unit)

@Composable
fun Ditto3dViewport(
    frameBitmap: ImageBitmap?,
    cameraProvider: () -> OrbitCamera,
    headsUpText: String = "",
    interactions: ViewportInteractions,
    modifier: Modifier = Modifier,
    directViewport: ViewportPresentation? = null,
    leftDragMode: LeftDragMode = LeftDragMode.Orbit,
    brushSelectRadiusPx: Float = DEFAULT_BRUSH_SELECT_RADIUS_PX,
    headsUpNote: String? = null,
    announcement: HeadsUpAnnouncement? = null,
    onAnnouncementEnded: (HeadsUpAnnouncement) -> Unit = {},
    viewportStats: String = "",
    showFps: Boolean = true,
    gizmoMode: GizmoMode = GizmoMode.Select,
    gizmoOrigin: Vec3? = null,
    gizmoLitPart: GizmoPartId? = null,
    gizmoRotatePreview: GizmoRotatePreview? = null,
    viewMenu: ViewMenuActions? = null,
    contextMenuItems: (() -> List<MenuItem>)? = null,
    cursorMenu: CursorMenuOverlay? = null,
    hudInsets: ViewportHudInsets = ViewportHudInsets(),
) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    var contextMenuPos by remember { mutableStateOf<Offset?>(null) }
    var lastPointerPos by remember { mutableStateOf<Offset?>(null) }
    var marquee by remember { mutableStateOf<MarqueeBox?>(null) }
    var circleOverlay by remember { mutableStateOf<CircleOverlay?>(null) }
    var lassoRevision by remember { mutableIntStateOf(0) }
    val dragSession = remember { ViewportDragSession() }

    val motion = LocalMotion.current
    val spaceFly = interactions.onSpaceMouseFly
    if (motion != null && spaceFly != null) {
        FlyEachFrame(
            motion = motion,
            findPivot = { interactions.findSpaceMousePivot?.invoke() ?: cameraProvider().target },
            onFly = spaceFly,
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(colors.window)) {
        val widthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }
        val heightPx = with(density) { maxHeight.toPx().toInt().coerceAtLeast(1) }
        interactions.onViewportResize(widthPx, heightPx)

        val invW = 1f / widthPx.toFloat()
        val invH = 1f / heightPx.toFloat()

        val latestCameraProvider by rememberUpdatedState(cameraProvider)
        val latestInteractions by rememberUpdatedState(interactions)
        val overlays = remember(brushSelectRadiusPx) {
            OverlaySetters(
                brushSelectRadiusPx = brushSelectRadiusPx,
                setMarquee = { marquee = it },
                setCircle = { circleOverlay = it },
                bumpLasso = { lassoRevision++ },
            )
        }
        val env = remember(widthPx, heightPx, leftDragMode, motion) {
            StepEnv(
                cameraProvider = { latestCameraProvider() },
                isFlying = { motion?.input?.recentlyFlying == true },
                sizePx = widthPx to heightPx,
                leftDragMode = leftDragMode,
                interactions = latestInteractions,
                session = dragSession,
            )
        }
        val stepHandler = remember(env, overlays) {
            { step: PointerFrameStep ->
                lastPointerPos = Offset(step.x, step.y)
                handleViewportStep(step, env, overlays)
            }
        }

        val hideOsPointer = leftDragMode == LeftDragMode.SculptOrOrbit
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hideOsPointer) Modifier.hideBrushPointer() else Modifier)
                .viewportPointerSteps(
                    onStep = stepHandler,
                    onPrimaryClick = { px, py, shift, ctrl ->
                        lastPointerPos = Offset(px, py)
                        contextMenuPos = null
                        cursorMenu?.onDismiss?.invoke()
                        interactions.onPrimaryPick(px * invW, py * invH, shift, ctrl)
                    },
                    onSecondaryClick = { px, py ->
                        lastPointerPos = Offset(px, py)
                        cursorMenu?.onDismiss?.invoke()
                        interactions.onSecondaryClick(px, py)
                        if (contextMenuItems != null) {
                            contextMenuPos = Offset(px, py)
                        }
                    },
                    onPrimaryPress = { info ->
                        lastPointerPos = Offset(info.x, info.y)
                        contextMenuPos = null
                        cursorMenu?.onDismiss?.invoke()
                        interactions.onPrimaryPress(info.x * invW, info.y * invH, info.shift, info.ctrl, info.alt)
                    },
                    onPrimaryRelease = { px, py, wasDrag, _ ->
                        interactions.onPrimaryRelease(px * invW, py * invH, wasDrag)
                    },
                    onButtonPress = { info ->
                        dragSession.kind = ActiveDragKind.NONE
                        dragSession.startX = info.x
                        dragSession.startY = info.y
                        dragSession.lassoPoints.clear()
                    },
                    onButtonRelease = { px, py, _, wasDrag, shift, ctrl ->
                        val ended = dragSession.kind
                        dragSession.kind = ActiveDragKind.NONE
                        marquee = null
                        circleOverlay = null
                        val lassoPts = dragSession.lassoPoints.toList()
                        dragSession.lassoPoints.clear()
                        lassoRevision++
                        when (ended) {
                            ActiveDragKind.ORBIT, ActiveDragKind.PAN -> if (wasDrag) interactions.onViewDragEnd()
                            ActiveDragKind.BRUSH_ADJUST -> interactions.onBrushAdjustEnd()
                            ActiveDragKind.MARQUEE -> if (wasDrag) {
                                interactions.onBoxSelect(
                                    dragSession.startX * invW,
                                    dragSession.startY * invH,
                                    px * invW,
                                    py * invH,
                                    shift,
                                    ctrl,
                                )
                            }
                            ActiveDragKind.LASSO_SELECT -> if (wasDrag && lassoPts.size >= MIN_LASSO_PTS) {
                                val smoothed = smoothLassoPolygon(lassoPts)
                                val flat = FloatArray(smoothed.size * 2)
                                for (i in smoothed.indices) {
                                    flat[i * 2] = smoothed[i].x * invW
                                    flat[i * 2 + 1] = smoothed[i].y * invH
                                }
                                interactions.onLassoSelect(flat, shift, ctrl)
                            }
                            else -> Unit
                        }
                    },
                    onExit = {
                        circleOverlay = null
                        interactions.onHoverExit()
                    },
                ),
        ) {
            if (directViewport != null) {
                directViewport.Present(frameBitmap, latestCameraProvider, Modifier.fillMaxSize())
            } else if (frameBitmap != null) {
                Canvas(Modifier.fillMaxSize()) {
                    drawImage(frameBitmap, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                }
            }

            ViewportHandles.Overlay(
                mode = gizmoMode,
                origin = gizmoOrigin,
                cameraProvider = latestCameraProvider,
                litPart = gizmoLitPart,
                rotatePreview = gizmoRotatePreview,
                modifier = Modifier.fillMaxSize(),
            )

            MarqueeOverlay { marquee }
            CircleSelectOverlay { circleOverlay }
            LassoSelectOverlay(dragSession.lassoPoints) { lassoRevision }

            HeadsUpOverlay(
                liveReadout = headsUpText.takeIf { it.isNotBlank() },
                liveNote = headsUpNote,
                announcement = announcement,
                onAnnouncementEnded = onAnnouncementEnded,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = hudInsets.headsUpTop),
            )

            if (viewportStats.isNotBlank()) {
                ViewportStatsHud(
                    text = viewportStats,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = hudInsets.bottomStart, bottom = 10.dp),
                )
            }

            if (showFps && directViewport != null) {
                ViewportFpsHud(
                    bridge = directViewport,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = hudInsets.bottomStart + 10.dp, top = hudInsets.headsUpTop),
                )
            }

            ViewCube(
                cameraProvider = latestCameraProvider,
                onLookFrom = interactions.onLookFrom,
                onSpinQuarter = interactions.onSpinQuarter,
                onDragOrbit = { dx, dy ->
                    val orbitRadPerPx = PI.toFloat() * invH
                    interactions.onOrbit(-dx * orbitRadPerPx, dy * orbitRadPerPx)
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = hudInsets.topEnd),
            )

            if (viewMenu != null) {
                ViewportViewMenu(
                    actions = viewMenu,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = hudInsets.bottomEnd, bottom = 10.dp),
                )
            }

            val menuAt = contextMenuPos
            if (menuAt != null && contextMenuItems != null) {
                Box(Modifier.offset { IntOffset(menuAt.x.roundToInt(), menuAt.y.roundToInt()) }) {
                    ActionBarPopupMenu(onDismiss = { contextMenuPos = null }, items = contextMenuItems(), preferAbove = false)
                }
            }
            if (cursorMenu != null) {
                val at = lastPointerPos ?: Offset(widthPx * 0.5f, heightPx * 0.5f)
                Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
                    ActionBarPopupMenu(onDismiss = cursorMenu.onDismiss, items = cursorMenu.items, preferAbove = false)
                }
            }
        }
    }
}

private fun handleViewportStep(step: PointerFrameStep, env: StepEnv, overlays: OverlaySetters) {
    val (widthPx, heightPx) = env.sizePx
    val invW = 1f / widthPx.toFloat()
    val invH = 1f / heightPx.toFloat()
    val interactions = env.interactions
    val session = env.session
    // 3DxWare turns a SpaceMouse cap pushed/tilted in an app without a 3DxWare profile into
    // synthetic mouse wheel notches too: ignore wheel zoom while SpaceMouse flight is active.
    if (step.wheelDeltaY != 0f && !env.isFlying()) {
        val zoomFactor = wheelZoomFactor(step.wheelDeltaY)
        val zoomAt = interactions.onZoomAt
        if (zoomAt != null) zoomAt(zoomFactor, step.x * invW, step.y * invH) else interactions.onZoom(zoomFactor)
    }
    if (step.buttons == 0) {
        if (env.leftDragMode == LeftDragMode.CircleSelect) {
            overlays.setCircle(CircleOverlay(step.x, step.y, overlays.brushSelectRadiusPx))
        } else {
            overlays.setCircle(null)
        }
        interactions.onHover(step.x * invW, step.y * invH)
        return
    }
    if (session.kind == ActiveDragKind.NONE) {
        session.kind = classifyDrag(step, env.leftDragMode, interactions)
        when (session.kind) {
            ActiveDragKind.ORBIT -> interactions.onOrbitStart(session.startX * invW, session.startY * invH)
            ActiveDragKind.PAN -> interactions.onPanStart(session.startX * invW, session.startY * invH)
            else -> Unit
        }
    }
    dispatchActiveDrag(step, env, overlays, invW, invH)
}

private fun dispatchActiveDrag(step: PointerFrameStep, env: StepEnv, overlays: OverlaySetters, invW: Float, invH: Float) {
    val (widthPx, heightPx) = env.sizePx
    val interactions = env.interactions
    val session = env.session
    when (session.kind) {
        ActiveDragKind.ORBIT -> {
            val orbitRadPerPx = PI.toFloat() * invH
            interactions.onOrbit(-step.deltaX * orbitRadPerPx, step.deltaY * orbitRadPerPx)
        }
        ActiveDragKind.PAN -> {
            val panPx = interactions.onPanPixels
            if (panPx != null) {
                panPx(step.deltaX, step.deltaY, heightPx)
            } else {
                val cam = env.cameraProvider()
                val worldH = 2f * cam.distance * tan(cam.fovDegrees * HALF * DEG_TO_RAD)
                val panScale = worldH * invH
                interactions.onPan(-step.deltaX * panScale, step.deltaY * panScale)
            }
        }
        ActiveDragKind.BRUSH_ADJUST -> interactions.onBrushAdjust(step.deltaX, step.deltaY)
        ActiveDragKind.PRIMARY_TOOL -> interactions.onPrimaryDrag(
            ViewportDragEvent(
                normX = step.x * invW,
                normY = step.y * invH,
                dxPx = step.deltaX,
                dyPx = step.deltaY,
                shift = step.shift,
                ctrl = step.control,
                pressure = step.pressure,
                isStylus = step.isStylus,
                isEraser = step.isEraser,
            ),
        )
        ActiveDragKind.MARQUEE -> overlays.setMarquee(
            MarqueeBox(
                startX = session.startX.coerceIn(0f, widthPx.toFloat()),
                startY = session.startY.coerceIn(0f, heightPx.toFloat()),
                endX = step.x.coerceIn(0f, widthPx.toFloat()),
                endY = step.y.coerceIn(0f, heightPx.toFloat()),
            ),
        )
        ActiveDragKind.CIRCLE_SELECT -> {
            val radiusPx = overlays.brushSelectRadiusPx
            overlays.setCircle(CircleOverlay(step.x, step.y, radiusPx))
            interactions.onCircleSelect(step.x * invW, step.y * invH, (radiusPx * 2f) * invH, true, step.control)
        }
        ActiveDragKind.LASSO_SELECT -> appendLassoPoint(step, session, overlays, widthPx.toFloat(), heightPx.toFloat())
        ActiveDragKind.NONE -> Unit
    }
}

private fun appendLassoPoint(step: PointerFrameStep, session: ViewportDragSession, overlays: OverlaySetters, maxW: Float, maxH: Float) {
    val pt = Offset(step.x.coerceIn(0f, maxW), step.y.coerceIn(0f, maxH))
    if (session.lassoPoints.isEmpty()) {
        session.lassoPoints.add(Offset(session.startX.coerceIn(0f, maxW), session.startY.coerceIn(0f, maxH)))
    }
    val last = session.lassoPoints.lastOrNull()
    if (last == null || (pt - last).getDistance() >= LASSO_MIN_STEP_PX) {
        session.lassoPoints.add(pt)
        overlays.bumpLasso()
    }
}

private fun isEditSelectMode(mode: LeftDragMode): Boolean =
    mode == LeftDragMode.BoxSelect || mode == LeftDragMode.CircleSelect || mode == LeftDragMode.LassoSelect

private fun classifyDrag(step: PointerFrameStep, leftDragMode: LeftDragMode, interactions: ViewportInteractions): ActiveDragKind {
    val primary = (step.buttons and PointerSteps.PRIMARY) != 0
    val secondary = (step.buttons and PointerSteps.SECONDARY) != 0
    val middle = (step.buttons and PointerSteps.MIDDLE) != 0
    return when {
        // Customizable Photoshop / Affinity / Substance brush size/strength drag in Sculpt & Paint modes.
        leftDragMode == LeftDragMode.SculptOrOrbit &&
            interactions.matchesBrushGesture(primary, secondary, step.control, step.alt, step.shift) ->
            ActiveDragKind.BRUSH_ADJUST
        // Alt+Left always orbits; Middle always pans (matches dittoCAD).
        step.alt && primary -> ActiveDragKind.ORBIT
        middle -> ActiveDragKind.PAN
        // In Edit selection modes, Right-drag orbits (Shift+Right pans) since Left-drag draws selection.
        secondary -> if (isEditSelectMode(leftDragMode) && !step.shift) ActiveDragKind.ORBIT else ActiveDragKind.PAN
        primary -> when {
            interactions.isPrimaryToolDragActive() -> ActiveDragKind.PRIMARY_TOOL
            leftDragMode == LeftDragMode.BoxSelect -> ActiveDragKind.MARQUEE
            leftDragMode == LeftDragMode.CircleSelect -> ActiveDragKind.CIRCLE_SELECT
            leftDragMode == LeftDragMode.LassoSelect -> ActiveDragKind.LASSO_SELECT
            // In Object mode (and Sculpt/Paint starting on empty void), Left-drag orbits (identical to dittoCAD!).
            else -> ActiveDragKind.ORBIT
        }
        else -> ActiveDragKind.NONE
    }
}

@Composable
private fun MarqueeOverlay(boxProvider: () -> MarqueeBox?) {
    val accent = LocalColors.current.accent
    Canvas(Modifier.fillMaxSize()) {
        val box = boxProvider() ?: return@Canvas
        val left = min(box.startX, box.endX)
        val top = min(box.startY, box.endY)
        val w = abs(box.endX - box.startX)
        val h = abs(box.endY - box.startY)
        if (w >= 1f && h >= 1f) {
            drawRect(color = accent.copy(alpha = MARQUEE_FILL_ALPHA), topLeft = Offset(left, top), size = Size(w, h))
            drawRect(
                color = accent.copy(alpha = MARQUEE_BORDER_ALPHA),
                topLeft = Offset(left, top),
                size = Size(w, h),
                style = Stroke(1.5f),
            )
        }
    }
}

@Composable
private fun CircleSelectOverlay(circleProvider: () -> CircleOverlay?) {
    val accent = LocalColors.current.accent
    Canvas(Modifier.fillMaxSize()) {
        val circle = circleProvider() ?: return@Canvas
        drawCircle(color = accent.copy(alpha = MARQUEE_FILL_ALPHA), radius = circle.radiusPx, center = Offset(circle.x, circle.y))
        drawCircle(
            color = accent.copy(alpha = MARQUEE_BORDER_ALPHA),
            radius = circle.radiusPx,
            center = Offset(circle.x, circle.y),
            style = Stroke(1.5f),
        )
    }
}

@Composable
private fun LassoSelectOverlay(points: List<Offset>, revision: () -> Int) {
    val accent = LocalColors.current.accent
    Canvas(Modifier.fillMaxSize()) {
        // Read revision strictly inside draw scope so dragging a lasso NEVER recomposes Ditto3dViewport.
        if (revision() < 0 || points.size < 2) return@Canvas
        val path = Path().apply {
            moveTo(points[0].x, points[0].y)
            if (points.size == 2) {
                lineTo(points[1].x, points[1].y)
            } else {
                for (i in 1 until points.lastIndex) {
                    val cur = points[i]
                    val next = points[i + 1]
                    quadraticTo(cur.x, cur.y, (cur.x + next.x) * HALF, (cur.y + next.y) * HALF)
                }
                lineTo(points.last().x, points.last().y)
            }
            close()
        }
        drawPath(path, color = accent.copy(alpha = MARQUEE_FILL_ALPHA))
        drawPath(path, color = accent.copy(alpha = MARQUEE_BORDER_ALPHA), style = Stroke(1.5f))
    }
}

private const val CHAIKIN_QUARTER = 0.25f

private fun smoothLassoPolygon(points: List<Offset>): List<Offset> {
    if (points.size < MIN_LASSO_PTS) return points
    val out = ArrayList<Offset>(points.size * 2)
    out.add(points[0])
    for (i in 1 until points.lastIndex) {
        val prev = points[i - 1]
        val cur = points[i]
        val next = points[i + 1]
        out.add(Offset((prev.x + cur.x * 2f + next.x) * CHAIKIN_QUARTER, (prev.y + cur.y * 2f + next.y) * CHAIKIN_QUARTER))
        out.add(Offset((cur.x + next.x) * HALF, (cur.y + next.y) * HALF))
    }
    out.add(points.last())
    return out
}

@Composable
private fun ViewportFpsHud(bridge: ViewportPresentation, modifier: Modifier = Modifier) {
    // Isolated in its own composable scope so 4 Hz FPS readout updates never recompose Ditto3dViewport.
    val text = bridge.hudText
    if (text.isBlank()) return
    val colors = LocalColors.current
    val base = LocalType.current.mono
    Label(
        text = text,
        style = TextStyle(
            fontFamily = base.fontFamily,
            fontSize = STATS_FONT_SP.sp,
            color = colors.accent,
            shadow = Shadow(color = colors.window.copy(alpha = STATS_HALO_ALPHA), offset = Offset.Zero, blurRadius = STATS_HALO_PX),
        ),
        color = colors.accent,
        modifier = modifier,
    )
}

@Composable
private fun ViewportStatsHud(text: String, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val base = LocalType.current.small
    Label(
        text = text,
        style = TextStyle(
            fontFamily = base.fontFamily,
            fontSize = STATS_FONT_SP.sp,
            color = colors.textMuted.copy(alpha = STATS_TEXT_ALPHA),
            shadow = Shadow(color = colors.window.copy(alpha = STATS_HALO_ALPHA), offset = Offset.Zero, blurRadius = STATS_HALO_PX),
        ),
        color = colors.textMuted.copy(alpha = STATS_TEXT_ALPHA),
        modifier = modifier,
    )
}

private const val HALF = 0.5f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val MARQUEE_FILL_ALPHA = 0.16f
private const val MARQUEE_BORDER_ALPHA = 0.85f
private const val STATS_FONT_SP = 11f
private const val STATS_TEXT_ALPHA = 0.78f
private const val STATS_HALO_ALPHA = 0.90f
private const val STATS_HALO_PX = 4f
private const val DEFAULT_BRUSH_SELECT_RADIUS_PX = 36f
private const val LASSO_MIN_STEP_PX = 2f
private const val MIN_LASSO_PTS = 3
