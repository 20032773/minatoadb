package org.adaway.ui.compose.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.flow.MutableStateFlow
import org.adaway.helper.PreferenceHelper

/**
 * Holds the reactive in-app haptic feedback preference so Compose screens
 * respond immediately when toggled in Settings.
 */
object HapticsController {
    val enabled: MutableStateFlow<Boolean> = MutableStateFlow(true)

    @Volatile
    private var initialized: Boolean = false

    fun initIfNeeded(context: Context) {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    enabled.value = PreferenceHelper.getHapticFeedback(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    fun setEnabled(context: Context, isEnabled: Boolean) {
        PreferenceHelper.setHapticFeedback(context.applicationContext, isEnabled)
        enabled.value = isEnabled
        initialized = true
    }
}

/**
 * Material 3 Expressive semantic haptic feedback helper backed by system
 * `HapticFeedbackConstants` via Compose [HapticFeedback] (respects both
 * Android system touch-feedback settings and the in-app haptics switch).
 */
class MinatoHaptics(
    private val hapticFeedback: HapticFeedback,
    private val isEnabled: Boolean
) {
    /** Crisp directional feedback for switches & checkboxes (`ToggleOn` / `ToggleOff`). */
    fun toggle(checked: Boolean) {
        if (!isEnabled) return
        hapticFeedback.performHapticFeedback(
            if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
        )
    }

    /** Tactile mechanical click for primary action buttons & FABs (`ContextClick`). */
    fun click() {
        if (!isEnabled) return
        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
    }

    /** Light detent tick for tab switches, chips, drawer items & radio choices (`SegmentTick`). */
    fun tick() {
        if (!isEnabled) return
        hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** Positive double-pulse confirmation for completed actions (`Confirm`). */
    fun confirm() {
        if (!isEnabled) return
        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    /** Crisp negative feedback for validation errors or failed operations (`Reject`). */
    fun reject() {
        if (!isEnabled) return
        hapticFeedback.performHapticFeedback(HapticFeedbackType.Reject)
    }
}

@Composable
fun rememberMinatoHaptics(): MinatoHaptics {
    val context = LocalContext.current
    remember(context) {
        HapticsController.initIfNeeded(context)
        true
    }
    val hapticFeedback = LocalHapticFeedback.current
    val enabled by HapticsController.enabled.collectAsState()
    return remember(hapticFeedback, enabled) {
        MinatoHaptics(hapticFeedback, enabled)
    }
}
