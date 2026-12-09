package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.OrbitCamera
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Image as SkiaImage

/**
 * Interactive 3D viewport composable consuming coalesced [viewportPointerSteps] and rendering
 * a [ImageBitmap] rasterized from off-heap `dittomesh` buffers.
 */
@Composable
fun Ditto3dViewport(
    frameBitmap: ImageBitmap?,
    camera: OrbitCamera,
    headsUpText: String,
    interactions: ViewportInteractions,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val density = LocalDensity.current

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
                    interactions.onZoom(zoomFactor)
                }
                val isMiddle = (step.buttons and PointerSteps.MIDDLE) != 0
                val isAltPrimary = step.alt && (step.buttons and PointerSteps.PRIMARY) != 0
                val isSecondary = (step.buttons and PointerSteps.SECONDARY) != 0
                val isPrimaryDrag = !step.alt && (step.buttons and PointerSteps.PRIMARY) != 0
                when {
                    isMiddle || isAltPrimary || isSecondary -> {
                        if (step.shift) {
                            val panScale = camera.distance * PAN_FACTOR * invH
                            interactions.onPan(-step.deltaX * panScale, step.deltaY * panScale)
                        } else {
                            interactions.onOrbit(-step.deltaX * ORBIT_RAD_PER_PX, step.deltaY * ORBIT_RAD_PER_PX)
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
                        interactions.onPrimaryPick(px * invW, py * invH, shift)
                    },
                    onPrimaryPress = { info ->
                        interactions.onPrimaryPress(info.x * invW, info.y * invH, info.shift, info.ctrl, info.alt)
                    },
                    onPrimaryRelease = { px, py, wasDrag, _ ->
                        interactions.onPrimaryRelease(px * invW, py * invH, wasDrag)
                    },
                    onExit = interactions.onHoverExit,
                ),
        ) {
            if (frameBitmap != null) {
                Image(
                    bitmap = frameBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (headsUpText.isNotBlank()) {
                val pillShape = RoundedCornerShape(6.dp)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .clip(pillShape)
                        .background(colors.panelRaised.copy(alpha = 0.90f))
                        .border(1.dp, colors.borderStrong, pillShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    BasicText(
                        text = headsUpText,
                        style = type.small.copy(color = colors.text),
                    )
                }
            }

            ViewCube(
                camera = camera,
                onLookFrom = interactions.onLookFrom,
                onSpinQuarter = interactions.onSpinQuarter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            )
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
private const val ORBIT_RAD_PER_PX = 0.008f
private const val PAN_FACTOR = 1.2f
private const val ZOOM_IN_FACTOR = 0.88f
private const val ZOOM_OUT_FACTOR = 1.14f
