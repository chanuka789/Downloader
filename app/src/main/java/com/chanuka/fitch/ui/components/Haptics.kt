package com.chanuka.fitch.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Tally's touch feedback: short, light ticks from the phone's own haptics. Android's standard
 * feedback is used, so it follows the phone's own setting (off when touch feedback is turned off).
 */
object Haptics {
    enum class Kind { Tap, Toggle, Tick, Confirm, Reject, LongPress }

    fun play(view: View, kind: Kind) {
        val k = when (kind) {
            Kind.Tap -> HapticFeedbackConstants.CONTEXT_CLICK
            Kind.Toggle -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CLOCK_TICK
            Kind.Tick -> if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK
            Kind.Confirm -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
            Kind.Reject -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            Kind.LongPress -> HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(k)
    }
}
