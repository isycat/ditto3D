package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.TextInput
import toolkit.ui.rememberHover
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.round

private val CONTROL_HEIGHT = 24.dp
private val CONTROL_RADIUS = 5.dp
private val ACCENT_BAR_HEIGHT = 2.dp
private const val CLICK_SLOP_PX = 3f
private const val FLOAT_DECIMALS_DEFAULT = 2
private const val FILL_ALPHA = 0.28f
private const val DECIMAL_BASE = 10f

/**
 * Tracks the screen/root bounds of whichever text field currently holds keyboard focus so a root
 * `onInitialPress` observer can clear focus on ANY click outside that field without breaking
 * caret clicks inside the focused field itself.
 */
class FocusedInputRegistry {
    @Volatile
    private var owner: Any? = null

    @Volatile
    private var bounds: Rect? = null

    fun setFocused(key: Any, rect: Rect?) {
        owner = key
        bounds = rect
    }

    fun clearFocused(key: Any) {
        if (owner === key) {
            owner = null
            bounds = null
        }
    }

    fun contains(x: Float, y: Float): Boolean = bounds?.contains(Offset(x, y)) == true
}

val LocalFocusedInputRegistry = compositionLocalOf<FocusedInputRegistry?> { null }

/**
 * Attaches root-bounds tracking to any `TextInput` or `SearchField` so clicking anywhere outside
 * it immediately blurs it while clicking inside it keeps focus for caret placement and selection.
 */
@Composable
fun Modifier.trackFocusedInput(): Modifier {
    val registry = LocalFocusedInputRegistry.current ?: return this
    val token = remember { Any() }
    var focused by remember { mutableStateOf(false) }
    var latestBounds by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(registry, token) {
        onDispose { registry.clearFocused(token) }
    }
    return this
        .onGloballyPositioned { coords ->
            latestBounds = coords.boundsInRoot()
            if (focused) registry.setFocused(token, latestBounds)
        }
        .onFocusChanged { state ->
            focused = state.isFocused || state.hasFocus
            if (focused) {
                registry.setFocused(token, latestBounds)
            } else {
                registry.clearFocused(token)
            }
        }
}

/**
 * `dittoCAD`-themed dropdown selector whose popup is always wrapped in [Ditto3dTheme] via
 * [ActionBarPopupMenu], eliminating unthemed grey/blue `EditorTheme` popups.
 */
@Composable
fun <T> DittoDropdown(
    selected: T,
    options: List<T>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String = { it.toString() },
    preferAbove: Boolean = false,
    separatorBefore: (T) -> Boolean = { false },
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    val borderColor = when {
        open -> colors.accent
        hover.hovered -> colors.borderStrong
        else -> colors.border
    }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(CONTROL_HEIGHT)
                .clip(shape)
                .background(colors.field)
                .border(1.dp, borderColor, shape)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null) { open = !open }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(
                text = label(selected),
                style = type.small,
                color = colors.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Spacer(Modifier.width(4.dp))
            Icon(Icons.ChevronDown, size = 12.dp, tint = colors.textMuted)
        }
        if (open) {
            val menuItems = options.flatMapIndexed { idx, option ->
                val item = MenuItem(
                    label = label(option),
                    checked = option == selected,
                    action = { onSelect(option) },
                )
                if (idx > 0 && separatorBefore(option)) listOf(MenuItem.SEPARATOR, item) else listOf(item)
            }
            ActionBarPopupMenu(
                items = menuItems,
                onDismiss = { open = false },
                preferAbove = preferAbove,
            )
        }
    }
}

/**
 * Direct-manipulation numeric slider matching `dittoCAD`'s `MaterialField` 1:1:
 * - Dragging horizontally maps pointer pixel X directly to `range` (`start + (x / widthPx) * span`)
 *   at ANY display DPI scale so the fill edge stays locked under the cursor.
 * - A quick click without dragging (or right-click) opens inline numeric entry (`Enter` commits, `Esc` cancels).
 * - Renders the exact fill proportion and a `2.dp` lavender accent line at the bottom of the filled bar.
 */
@Composable
fun DittoSliderField(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    decimals: Int = FLOAT_DECIMALS_DEFAULT,
    suffix: String = "",
    logScale: Boolean = false,
    onFinished: () -> Unit = {},
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val focusManager = LocalFocusManager.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var pressX by remember { mutableFloatStateOf(0f) }
    var movedDuringPress by remember { mutableStateOf(false) }

    val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f)
    val useLog = logScale && range.start > 0f && range.endInclusive > range.start
    val clamped = value.coerceIn(range.start, range.endInclusive)
    val fraction = if (useLog) {
        (ln(clamped / range.start) / ln(range.endInclusive / range.start)).coerceIn(0f, 1f)
    } else {
        ((clamped - range.start) / span).coerceIn(0f, 1f)
    }
    val displayDecimals = if (useLog) adaptiveLogDecimals(clamped) else decimals
    val formatted = formatSliderNumber(clamped, displayDecimals, suffix)

    val fillColor = colors.selection.copy(alpha = if (dragging) 0.78f else 0.52f)
    val accentLine = colors.accent.copy(alpha = if (dragging || hover.hovered) 0.95f else FILL_ALPHA + 0.35f)
    val borderColor = when {
        editing || dragging -> colors.accent
        hover.hovered -> colors.borderStrong
        else -> colors.border
    }

    if (editing) {
        SliderInlineInput(
            initial = formatSliderNumber(clamped, displayDecimals, ""),
            range = range,
            modifier = modifier.fillMaxWidth().height(CONTROL_HEIGHT),
            onCommit = { parsed ->
                editing = false
                onChange(parsed)
                onFinished()
            },
            onCancel = { editing = false },
        )
        return
    }

    val resizeCursor = remember { horizontalResizeCursor }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(CONTROL_HEIGHT)
            .clip(shape)
            .background(colors.field)
            .drawBehind {
                val fillW = (size.width * fraction).coerceIn(0f, size.width)
                if (fillW > 0.5f) {
                    drawRect(color = fillColor, topLeft = Offset.Zero, size = Size(fillW, size.height))
                    val barH = ACCENT_BAR_HEIGHT.toPx()
                    drawRect(color = accentLine, topLeft = Offset(0f, size.height - barH), size = Size(fillW, barH))
                }
            }
            .border(1.dp, borderColor, shape)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .hoverable(hover.source)
            .pointerHoverIcon(resizeCursor)
            .canvasPointerDrag(
                onPress = { sample ->
                    focusManager.clearFocus(force = true)
                    if (sample.secondary) {
                        editing = true
                    } else {
                        pressX = sample.x
                        movedDuringPress = false
                        dragging = true
                    }
                },
                onDrag = { sample ->
                    if (dragging) {
                        if (!movedDuringPress && abs(sample.x - pressX) > CLICK_SLOP_PX) {
                            movedDuringPress = true
                        }
                        if (movedDuringPress) {
                            val t = (sample.x / widthPx).coerceIn(0f, 1f)
                            val next = if (useLog) {
                                range.start * exp(t * ln(range.endInclusive / range.start))
                            } else {
                                range.start + t * span
                            }
                            val nextDec = if (useLog) adaptiveLogDecimals(next) else decimals
                            onChange(roundToDecimals(next, nextDec).coerceIn(range.start, range.endInclusive))
                        }
                    }
                },
                onRelease = {
                    if (dragging) {
                        dragging = false
                        if (!movedDuringPress) {
                            editing = true
                        } else {
                            onFinished()
                        }
                    }
                },
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Label(
            text = formatted,
            style = type.mono,
            color = colors.text,
            maxLines = 1,
        )
    }
}

@Composable
private fun SliderInlineInput(
    initial: String,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier,
    onCommit: (Float) -> Unit,
    onCancel: () -> Unit,
) {
    InlineNumericEdit(
        initial = initial,
        onCommit = { raw ->
            val parsed = raw.trim().toFloatOrNull()
            if (parsed != null) onCommit(parsed.coerceIn(range.start, range.endInclusive)) else onCancel()
        },
        onCancel = onCancel,
        modifier = modifier,
    )
}

@Composable
private fun InlineNumericEdit(initial: String, onCommit: (String) -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    val requester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    TextInput(
        value = initial,
        onCommit = { raw ->
            if (!closed) {
                closed = true
                onCommit(raw)
            }
        },
        selectOnFocus = true,
        onEscape = {
            if (!closed) {
                closed = true
                onCancel()
            }
        },
        modifier = modifier
            .focusRequester(requester)
            .trackFocusedInput()
            .onFocusChanged { state ->
                if (state.isFocused || state.hasFocus) {
                    hadFocus = true
                } else if (hadFocus && !closed) {
                    closed = true
                    onCancel()
                }
            },
    )
}

private const val LOG_TINY_LIMIT = 0.01f
private const val LOG_SMALL_LIMIT = 0.1f
private const val LOG_MED_LIMIT = 10f
private const val LOG_LARGE_LIMIT = 100f
private const val DECIMALS_TINY = 4
private const val DECIMALS_SMALL = 3

private fun adaptiveLogDecimals(value: Float): Int = when {
    value < LOG_TINY_LIMIT -> DECIMALS_TINY
    value < LOG_SMALL_LIMIT -> DECIMALS_SMALL
    value < LOG_MED_LIMIT -> FLOAT_DECIMALS_DEFAULT
    value < LOG_LARGE_LIMIT -> 1
    else -> 0
}

private fun roundToDecimals(value: Float, decimals: Int): Float {
    if (decimals <= 0) return round(value)
    var scale = 1f
    repeat(decimals) { scale *= DECIMAL_BASE }
    return round(value * scale) / scale
}

private fun formatSliderNumber(value: Float, decimals: Int, suffix: String): String {
    val clean = if (abs(value) < 1e-6f) 0f else value
    val num = if (decimals <= 0) {
        round(clean).toInt().toString()
    } else {
        formatFixed(clean, decimals)
    }
    return if (suffix.isEmpty()) num else "$num$suffix"
}

private const val SCRUB_PX_PER_STEP = 6f

/**
 * DPI-accurate unbounded numeric scrub field matching [DittoSliderField]'s exact geometry (`24.dp` tall,
 * `5.dp` radius, optional X/Y/Z axis bottom bar): drag horizontally to scrub cleanly at any display scale,
 * or click to type an exact value (`Enter` commits, `Esc` cancels).
 */
@Composable
fun DittoNumberField(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    step: Float = 0.05f,
    decimals: Int = FLOAT_DECIMALS_DEFAULT,
    accent: Color? = null,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val focusManager = LocalFocusManager.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    var dragging by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var pressX by remember { mutableFloatStateOf(0f) }
    var startValue by remember { mutableFloatStateOf(value) }
    var moved by remember { mutableStateOf(false) }

    if (editing) {
        InlineNumericEdit(
            initial = formatSliderNumber(value, decimals, ""),
            onCommit = { raw ->
                editing = false
                raw.trim().toFloatOrNull()?.let { onChange(roundToDecimals(it, decimals)) }
            },
            onCancel = { editing = false },
            modifier = modifier.fillMaxWidth().height(CONTROL_HEIGHT),
        )
        return
    }

    val accentBar = (accent ?: colors.accent).copy(alpha = if (dragging || hover.hovered) 0.95f else 0.65f)
    val borderColor = when {
        dragging -> accent ?: colors.accent
        hover.hovered -> colors.borderStrong
        else -> colors.border
    }
    val resizeCursor = remember { horizontalResizeCursor }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(CONTROL_HEIGHT)
            .clip(shape)
            .background(colors.field)
            .drawBehind {
                if (accent != null) {
                    val barH = ACCENT_BAR_HEIGHT.toPx()
                    drawRect(color = accentBar, topLeft = Offset(0f, size.height - barH), size = Size(size.width, barH))
                }
            }
            .border(1.dp, borderColor, shape)
            .hoverable(hover.source)
            .pointerHoverIcon(resizeCursor)
            .canvasPointerDrag(
                onPress = { s ->
                    focusManager.clearFocus(force = true)
                    if (s.secondary) {
                        editing = true
                    } else {
                        pressX = s.x
                        startValue = value
                        moved = false
                        dragging = true
                    }
                },
                onDrag = { s ->
                    if (dragging) {
                        val dx = s.x - pressX
                        if (!moved && abs(dx) > CLICK_SLOP_PX) moved = true
                        if (moved) {
                            val next = startValue + (dx / SCRUB_PX_PER_STEP) * step
                            onChange(roundToDecimals(next, decimals))
                        }
                    }
                },
                onRelease = {
                    if (dragging) {
                        dragging = false
                        if (!moved) editing = true
                    }
                },
            )
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Label(formatSliderNumber(value, decimals, ""), style = type.mono, color = colors.text, maxLines = 1)
    }
}
