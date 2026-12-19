package com.rawr.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rawr.camera.architecture.CaptureDispatch
import com.rawr.camera.architecture.SetCaptureSelfTimer
import com.rawr.camera.i18n.tr
import com.rawr.camera.model.AutoTriggerSetting
import com.rawr.camera.model.CaptureMode
import com.rawr.camera.model.CaptureUiState
import com.rawr.camera.model.Orientation
import com.rawr.camera.settings.model.SelfTimer

/**
 * Rawr 17U fork: the TIMER button's menu - the two ways the photo takes itself, side by side: the self-timer and
 * AUTO TRIGGER (capture/single/AutoTrigger.cpp). Opens like the format menu: a drop-down held upright, the app's
 * own turned panel held sideways, the tray of keys in the Dock layout.
 */
internal object AutoTriggerControl {
    /** The saved setting (AutoTriggerSetting id), kept by MainActivity. */
    var setting by mutableStateOf(0)
    /** Saves a new setting; set by MainActivity. */
    var onSet: (Int) -> Unit = {}
}

private val TimerChoices = listOf(SelfTimer.Off, SelfTimer.ThreeSeconds, SelfTimer.FiveSeconds, SelfTimer.TenSeconds)

private fun AutoTriggerSetting.trayLabel(): String = when (this) {
    AutoTriggerSetting.Off -> "OFF"
    AutoTriggerSetting.MotionLow -> "MOT L"
    AutoTriggerSetting.MotionMedium -> "MOT M"
    AutoTriggerSetting.MotionHigh -> "MOT H"
    AutoTriggerSetting.LightningLow -> "LGT L"
    AutoTriggerSetting.LightningMedium -> "LGT M"
    AutoTriggerSetting.LightningHigh -> "LGT H"
}

/**
 * [tray] is the key's value and [trayName] the small name under it in the Dock tray: "Timer" or "Auto", so the two
 * OFF keys read apart (Dec 19 screenshot: two bare OFF keys, the names cut to "Motion · Lo").
 */
private class MenuOption(
    val label: String, val tray: String, val trayName: String, val selected: Boolean, val tag: String, val pick: () -> Unit
)

private fun menuGroups(state: CaptureUiState, dispatch: CaptureDispatch): List<Pair<String, List<MenuOption>>> {
    val auto = AutoTriggerSetting.fromId(AutoTriggerControl.setting)
    val timer = "Timer" to TimerChoices.map { t ->
        MenuOption(t.label, t.shortLabel, "Timer", t == state.selfTimer, "topbar_timer_${t.name}") { dispatch(SetCaptureSelfTimer(t)) }
    }
    // AUTO TRIGGER works in Photo only: video's TIMER menu holds the timer alone.
    if (state.captureMode != CaptureMode.Photo) return listOf(timer)
    return listOf(
        timer,
        "Auto Trigger" to AutoTriggerSetting.entries.map { a ->
            MenuOption(a.label, a.trayLabel(), "Auto", a == auto, "topbar_auto_${a.name}") { AutoTriggerControl.onSet(a.id) }
        }
    )
}

/** Opens the menu (Dock: its tray). Returns true when the caller should show [ShutterTimerMenu] itself. */
internal fun openShutterTimerMenu(state: CaptureUiState, dispatch: CaptureDispatch): Boolean {
    if (!DockLayout.active) return true
    val groups = menuGroups(state, dispatch)
    DockTray.toggle(DockTray.Spec("timer_auto", "TIMER · AUTO", groups.flatMap { (_, options) ->
        options.map { o -> DockTray.Item(o.tray, o.trayName, o.selected, o.tag, o.pick) }
    }))
    return false
}

@Composable
internal fun ShutterTimerMenu(open: Boolean, onDismiss: () -> Unit, state: CaptureUiState, dispatch: CaptureDispatch) {
    val haptics = LocalCaptureHaptics.current
    val groups = menuGroups(state, dispatch)
    if (state.orientation == Orientation.Landscape) {
        // The Activity stays portrait: a drop-down would read sideways, so the app's own turned panel opens instead.
        if (!open) return
        val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.roundToPx() }
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopStart,
            offset = androidx.compose.ui.unit.IntOffset(0, gap),
            onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.PopupProperties(focusable = true)
        ) {
            val shape = RoundedCornerShape(12.dp)
            androidx.compose.foundation.layout.Row(
                Modifier
                    .uprightPanelInLandscape(state.orientation)
                    .background(Color.Black.copy(alpha = .85f), shape)
                    .border(1.dp, CaptureColors.Outline, shape)
                    .padding(vertical = 4.dp)
            ) {
                groups.forEach { (group, options) ->
                    Column(Modifier.width(IntrinsicSize.Max)) {
                        Text(tr(group), color = CaptureColors.Muted, fontSize = 10.sp,
                            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp))
                        options.forEach { o ->
                            Text(
                                tr(o.label),
                                color = if (o.selected) CaptureColors.Accent else Color.White,
                                fontWeight = if (o.selected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp,
                                maxLines = 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.selection()
                                        onDismiss()
                                        o.pick()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag(o.tag)
                            )
                        }
                    }
                }
            }
        }
    } else DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        groups.forEach { (group, options) ->
            Text(tr(group), color = CaptureColors.Muted, fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            options.forEach { o ->
                DropdownMenuItem(
                    text = {
                        Text(
                            tr(o.label),
                            color = if (o.selected) CaptureColors.Accent else Color.Unspecified,
                            fontWeight = if (o.selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        haptics.selection()
                        onDismiss()
                        o.pick()
                    },
                    modifier = Modifier.testTag(o.tag)
                )
            }
        }
    }
}
