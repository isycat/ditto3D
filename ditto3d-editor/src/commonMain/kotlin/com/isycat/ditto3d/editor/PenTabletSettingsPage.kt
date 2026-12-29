package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import com.isycat.ditto3d.core.BrushGestureAxis
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.BrushGestureTrigger
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.PreferencesPage
import toolkit.appshell.switchSetting

private val usualPen = PenTabletPreferences()
private val usualGesture = BrushGesturePreferences()
private val sensitivities = Limits(0.25..3.0, Shown.Times)
private val smoothing = Limits(0.0..0.9, Shown.Percent)
private val spacings = Limits(0.04..0.5, Shown.Percent)

/** The field beside a switch ends where the others do. */
private val BESIDE_SWITCH = 210.dp

/** The mouse gesture that sizes the brush, what the pen's pressure changes, its curves, and a pad to try them on. */
internal fun createPenTabletPreferencesPage(): PreferencesPage = PreferencesPage.of(
    title = Ditto3dStrings.prefBrushTitle(),
    icon = DittoIcons.Edit,
    description = Ditto3dStrings.prefPenDesc(),
    id = "ditto3d.pen",
    onReset = {
        Ditto3dPreferencesPages.penPrefs = PenTabletPreferences()
        Ditto3dPreferencesPages.brushGesturePrefs = BrushGesturePreferences()
    },
) {
    val pen = Ditto3dPreferencesPages.penPrefs
    listOf(
        SettingsSection(Ditto3dStrings.prefGesture(), gestureSettings(Ditto3dPreferencesPages.brushGesturePrefs)),
        SettingsSection(Ditto3dStrings.prefPenTitle(), pressureSettings(pen) + strokeSettings(pen) + curveSetting(pen)),
    )
}

private fun updateGesture(change: (BrushGesturePreferences) -> BrushGesturePreferences) {
    Ditto3dPreferencesPages.brushGesturePrefs = change(Ditto3dPreferencesPages.brushGesturePrefs)
}

private fun updatePen(change: (PenTabletPreferences) -> PenTabletPreferences) {
    Ditto3dPreferencesPages.penPrefs = change(Ditto3dPreferencesPages.penPrefs)
}

private fun gestureSettings(gesture: BrushGesturePreferences): List<Setting> = buildList {
    add(
        switchSetting(
            Ditto3dStrings.prefGestureEnable(),
            Ditto3dStrings.prefGestureEnableDesc(),
            gesture.enabled,
            usualGesture.enabled,
        ) { on ->
            updateGesture { it.copy(enabled = on) }
        },
    )
    if (!gesture.enabled) return@buildList
    val triggers = BrushGestureTrigger.entries.map { Option(it, triggerLabel(it)) }
    add(
        pick(Ditto3dStrings.prefGestureTrigger(), "", triggers, gesture.trigger, Start(usualGesture.trigger)) { trigger ->
            updateGesture { it.copy(trigger = trigger) }
        },
    )
    val axes = BrushGestureAxis.entries.map { Option(it, axisLabel(it)) }
    add(
        pick(Ditto3dStrings.prefGestureHorizontal(), "", axes, gesture.horizontalAxis, Start(usualGesture.horizontalAxis)) { axis ->
            updateGesture { it.copy(horizontalAxis = axis) }
        },
    )
    add(
        pick(Ditto3dStrings.prefGestureVertical(), "", axes, gesture.verticalAxis, Start(usualGesture.verticalAxis)) { axis ->
            updateGesture { it.copy(verticalAxis = axis) }
        },
    )
    val sensitivity = Start(usualGesture.sensitivity)
    add(
        amount(Ditto3dStrings.prefGestureSensitivity(), "", gesture.sensitivity, sensitivities, sensitivity) { value ->
            updateGesture { it.copy(sensitivity = value) }
        },
    )
    add(
        amount(
            Ditto3dStrings.prefGestureDeadzone(),
            Ditto3dStrings.prefGestureDeadzoneDesc(),
            gesture.axisDeadzoneDeg,
            Limits(0.0..BrushGesturePreferences.MAX_AXIS_DEADZONE_DEG.toDouble(), Shown.Degrees),
            Start(usualGesture.axisDeadzoneDeg),
        ) { value -> updateGesture { it.copy(axisDeadzoneDeg = value) } },
    )
}

private fun triggerLabel(trigger: BrushGestureTrigger): String = when (trigger) {
    BrushGestureTrigger.CtrlAltDrag -> Ditto3dStrings.prefGestureCtrlAlt()
    BrushGestureTrigger.CtrlRightDrag -> Ditto3dStrings.prefGestureCtrlRight()
    BrushGestureTrigger.AltRightDrag -> Ditto3dStrings.prefGestureAltRight()
    BrushGestureTrigger.ShiftRightDrag -> Ditto3dStrings.prefGestureShiftRight()
}

private fun axisLabel(axis: BrushGestureAxis): String = when (axis) {
    BrushGestureAxis.Radius -> Ditto3dStrings.brushRadius()
    BrushGestureAxis.Strength -> Ditto3dStrings.brushStrength()
    BrushGestureAxis.Flow -> Ditto3dStrings.brushFlow()
    BrushGestureAxis.Spacing -> Ditto3dStrings.brushSpacing()
    BrushGestureAxis.None -> Ditto3dStrings.prefGestureNone()
}

/** Whether pressure changes something, and how much of it is left at the lightest touch. */
private class Pressure(val on: Boolean, val floor: Float)

private fun pressureSetting(name: String, about: String, now: Pressure, usual: Pressure, onChange: (Pressure) -> Unit): Setting = Setting(
    name,
    about,
    default = Shown.Percent.text(usual.floor).takeIf { now.on != usual.on || now.floor != usual.floor },
    onDefault = { onChange(usual) },
) {
    Switch(now.on, { onChange(Pressure(it, now.floor)) }, name)
    Row(Modifier.width(BESIDE_SWITCH)) {
        AmountField(name, now.floor, 0.0..1.0, Shown.Percent, { onChange(Pressure(now.on, it)) }, enabled = now.on)
    }
}

private fun pressureSettings(pen: PenTabletPreferences): List<Setting> = listOf(
    switchSetting(Ditto3dStrings.prefPenEnable(), Ditto3dStrings.prefPenDesc(), pen.enabled, usualPen.enabled) { on ->
        updatePen { it.copy(enabled = on) }
    },
    pressureSetting(
        Ditto3dStrings.prefPressureRadius(),
        Ditto3dStrings.prefPenRadiusTip(),
        Pressure(pen.pressureAffectsRadius, pen.radiusMinRatio),
        Pressure(usualPen.pressureAffectsRadius, usualPen.radiusMinRatio),
    ) { next -> updatePen { it.copy(pressureAffectsRadius = next.on, radiusMinRatio = next.floor) } },
    pressureSetting(
        Ditto3dStrings.prefPressureStrength(),
        Ditto3dStrings.prefPenStrengthTip(),
        Pressure(pen.pressureAffectsStrength, pen.strengthMinRatio),
        Pressure(usualPen.pressureAffectsStrength, usualPen.strengthMinRatio),
    ) { next -> updatePen { it.copy(pressureAffectsStrength = next.on, strengthMinRatio = next.floor) } },
    pressureSetting(
        Ditto3dStrings.prefPressureOpacity(),
        Ditto3dStrings.prefPenOpacityTip(),
        Pressure(pen.pressureAffectsOpacity, pen.opacityMinRatio),
        Pressure(usualPen.pressureAffectsOpacity, usualPen.opacityMinRatio),
    ) { next -> updatePen { it.copy(pressureAffectsOpacity = next.on, opacityMinRatio = next.floor) } },
)

private fun strokeSettings(pen: PenTabletPreferences): List<Setting> = listOf(
    switchSetting(Ditto3dStrings.prefPenAutoEraser(), "", pen.autoSwitchEraser, usualPen.autoSwitchEraser) { on ->
        updatePen { it.copy(autoSwitchEraser = on) }
    },
    amount(Ditto3dStrings.prefPenSmoothing(), "", pen.strokeSmoothing, smoothing, Start(usualPen.strokeSmoothing)) { value ->
        updatePen { it.copy(strokeSmoothing = value) }
    },
    amount(Ditto3dStrings.prefPenSpacing(), "", pen.strokeSpacing, spacings, Start(usualPen.strokeSpacing)) { value ->
        updatePen { it.copy(strokeSpacing = value) }
    },
)

private fun curveSetting(pen: PenTabletPreferences): Setting = Setting(
    Ditto3dStrings.prefPenCurveTitle(),
    others = listOf(Ditto3dStrings.prefPenTestPad()),
    // Tells the page that it can be put back.
    default = "".takeIf { pen.radiusCurve != usualPen.radiusCurve || pen.strengthCurve != usualPen.strengthCurve },
    row = { PenCurveAndPad(pen, ::updatePen) },
)
