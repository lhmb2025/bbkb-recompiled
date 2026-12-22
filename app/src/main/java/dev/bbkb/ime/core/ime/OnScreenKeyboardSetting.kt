package dev.bbkb.ime.core.ime

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import dev.bbkb.ime.core.device.config.model.DeviceQuirk
import dev.bbkb.ime.core.device.profile.DeviceProfile

/**
 * Android's "Use on-screen keyboard" setting (Physical keyboard page) on phones whose firmware
 * drops the keyboard's insets while it is off ([DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING]).
 * BBKB asks for it there, and does not take it as a request for the full on-screen keyboard.
 */
object OnScreenKeyboardSetting {

    /** Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD: hidden in the SDK, readable by any app. */
    internal const val KEY = "show_ime_with_hard_keyboard"

    private var reminded = false

    @JvmStatic
    fun isNeededOnThisPhone(): Boolean =
        DeviceProfile.current().hasQuirk(DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING)

    /** The part of InputMethodService.onEvaluateInputViewShown() that does not read the setting. */
    @JvmStatic
    fun physicalKeysUnavailable(configuration: Configuration): Boolean =
        configuration.keyboard == Configuration.KEYBOARD_NOKEYS ||
            configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES

    /** Whether this phone needs the setting and it is off. False if it cannot be read. */
    @JvmStatic
    fun isOffButNeeded(context: Context): Boolean = isNeededOnThisPhone() && try {
        Settings.Secure.getInt(context.contentResolver, KEY, 0) == 0
    } catch (refused: SecurityException) {
        false
    }

    /** True once per process, while the setting is off; the settings home page keeps linking to it. */
    fun takeReminder(context: Context): Boolean {
        if (reminded || !isOffButNeeded(context)) return false
        reminded = true
        return true
    }

    /** Android's Physical keyboard page, else its keyboard list, else the Settings app. */
    fun settingsPages(): List<Intent> = listOf(
        Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS),
        Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    internal fun resetForTest() {
        reminded = false
    }
}
