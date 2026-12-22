package dev.bbkb.ime.keyboard

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import dev.bbkb.ime.R
import dev.bbkb.ime.core.device.profile.DeviceProfile
import dev.bbkb.ime.core.layout.LetterLayout
import dev.bbkb.ime.core.settings.util.SettingsManager
import kotlin.math.roundToInt

/**
 * Phones with a three-row keypad (BlackBerry Passport, Zinwa P26): a punctuation row stays on
 * screen above the keys, and its ?123 opens symbol pages laid out like the keypad.
 */
object ThreeRowKeypad {

    /** `KeyboardId` elements drawn for the keypad: alphabet to number, then uri, password and postal. */
    private val KEYPAD_ELEMENTS = (100..111).toSet() + (135..137)

    @JvmStatic
    fun isThisPhone(): Boolean =
        LetterLayout.KEYPAD_TYPE_THREE_ROW == DeviceProfile.current().effectiveKeypadType

    /** Whether [elementId] is one of this phone's keypad layouts, not its full on-screen keyboard. */
    @JvmStatic
    fun draws(elementId: Int): Boolean = elementId in KEYPAD_ELEMENTS && isThisPhone()

    /** A share of the whole screen's height, scaled by the keyboard height setting. */
    @JvmStatic
    fun rowHeight(context: Context): Int {
        val screen = DisplayMetrics()
        @Suppress("DEPRECATION") // The whole display, in every Android version; a window's metrics leave out bars.
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(screen)
        val share = context.resources.getFraction(R.fraction.config_three_row_keypad_row_height, screen.heightPixels, screen.heightPixels)
        return (share * SettingsManager.getEffectiveKeyboardHeightScale()).roundToInt()
    }
}
