package dev.bbkb.ime.core.ime

import android.content.res.Configuration
import dev.bbkb.ime.core.device.config.model.DeviceQuirk
import dev.bbkb.ime.core.device.profile.DeviceProfile

/**
 * Android's "Use on-screen keyboard" setting (Physical keyboard page) on phones whose firmware
 * drops the keyboard's insets while it is off ([DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING]).
 * There it is no request for the full on-screen keyboard.
 */
object OnScreenKeyboardSetting {

    @JvmStatic
    fun isNeededOnThisPhone(): Boolean =
        DeviceProfile.current().hasQuirk(DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING)

    /** The part of InputMethodService.onEvaluateInputViewShown() that does not read the setting. */
    @JvmStatic
    fun physicalKeysUnavailable(configuration: Configuration): Boolean =
        configuration.keyboard == Configuration.KEYBOARD_NOKEYS ||
            configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES
}
