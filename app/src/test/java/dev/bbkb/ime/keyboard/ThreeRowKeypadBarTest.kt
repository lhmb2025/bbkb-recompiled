package dev.bbkb.ime.keyboard

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.core.device.profile.DeviceCapabilities
import dev.bbkb.ime.core.device.profile.DeviceProfile
import dev.bbkb.ime.core.locale.ResourceLocaleUtils
import dev.bbkb.ime.core.locale.RichInputMethodManager
import dev.bbkb.ime.keyboard.inputboard.BoardKeyboardFactory
import dev.bbkb.ime.keyboard.inputboard.emoji.EmojiTestEnv
import dev.bbkb.ime.keyboard.internal.KeyboardIconSet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The BlackBerry Passport's punctuation row under the suggestions: three-row keypads only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThreeRowKeypadBarTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private var savedProfile: Any? = null

    @Before
    fun setUp() {
        savedProfile = ReflectionHelpers.getStaticField(DeviceProfile::class.java, PROFILE_FIELD)
        ResourceLocaleUtils.reinit(app)
        RichInputMethodManager.init(app)
        EmojiTestEnv.useSettings(EmojiTestEnv.settings())
    }

    @After
    fun tearDown() {
        ReflectionHelpers.setStaticField(DeviceProfile::class.java, PROFILE_FIELD, savedProfile)
        KeyboardBuilder.clearKeyboardCache()
    }

    private fun bar(
        keypadType: String,
        element: Int = 0,
        keypad: String = "qwerty",
        locale: String = "en_US",
        layoutSet: String = "qwerty",
    ): Keyboard {
        DeviceProfile.installForTest(
            DeviceCapabilities.forShape(DeviceCapabilities.DetectedDeviceType.PKB, true, false, false, keypad, keypadType),
        )
        KeyboardBuilder.clearKeyboardCache()
        val subtype = InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale(locale)
            .setSubtypeMode("keyboard").setSubtypeExtraValue("KeyboardLayoutSet=$layoutSet").build()
        val editor = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        return KeyboardBuilder.Builder(BoardKeyboardFactory.themedContext(app), editor)
            .setKeyboardGeometry(1080, 900).setSubtype(subtype).build().getKeyboardForShift(element, true)
    }

    private fun punctuation(keyboard: Keyboard): String =
        keyboard.keys.filter { it.code > 32 }.sortedBy { it.x }.joinToString("") { it.code.toChar().toString() }

    @Test
    fun aThreeRowKeypadHasThePassportRow_inEverySpelling() {
        for (type in listOf("3row", "3 3row", "3")) {
            val keyboard = bar(type)
            assertEquals(type, ",':!?.", punctuation(keyboard))
            assertEquals("$type: one row", 1, keyboard.keys.filter { it.code > 32 }.map { it.y }.distinct().size)
            assertTrue("$type: takes up space", keyboard.mOccupiedHeight > 0)
        }
    }

    @Test
    fun otherKeypadsHaveNoRow() {
        for (type in listOf("4row", "none")) assertEquals(type, "", punctuation(bar(type)))
    }

    @Test
    fun everySymbolOnBothPagesHasItsPhysicalKey() {
        for (element in listOf(5, 6)) {
            val hinted = bar("3row", element).keys.filter { it.hintLabel != null && it.scanCode > 0 }
            assertEquals("page ${element - 4}", "QWERTYUIOPASDFGHJKLZXCVBNM",
                hinted.sortedBy { it.scanCode }.joinToString("") { it.hintLabel!! })
            // K's own key code is the code of the apostrophe, O's the code of '+'.
            for (key in hinted) assertEquals(key.hintLabel, key.code, KeyboardSwitcher.symbolOn(key).codePoint)
        }
    }

    private fun symbols(keyboard: Keyboard): String =
        keyboard.keys.filter { it.scanCode > 0 }.sortedBy { it.scanCode }.joinToString("") { it.code.toChar().toString() }

    @Test
    fun pageOneKeepsEachSymbolInPlace_onEveryBaseLayout() {
        val letters = mapOf(
            "qwerty" to "QWERTYUIOPASDFGHJKLZXCVBNM",
            "qwertz" to "QWERTZUIOPASDFGHJKLYXCVBNM",
            "azerty" to "AZERTYUIOPQSDFGHJKLWXCVBNM",
        )
        for ((keypad, hints) in letters) {
            val page = bar("3row", 5, keypad)
            assertEquals(keypad, PAGE_ONE + "$", symbols(page))
            assertEquals(keypad, hints, page.keys.filter { it.scanCode > 0 }.sortedBy { it.scanCode }
                .joinToString("") { it.hintLabel.orEmpty() })
        }
        for ((locale, set) in listOf("en_US" to "colemak", "ar" to "arabic", "ru" to "east_slavic", "fr" to "azerty")) {
            assertEquals("$locale $set", PAGE_ONE, symbols(bar("3row", 5, locale = locale, layoutSet = set)).dropLast(1))
        }
    }

    @Test
    fun theLastKeyOfPageOneTypesTheLocalCurrency() {
        for ((locale, sign) in listOf("en_US" to '$', "en_GB" to '£', "de" to '€')) {
            assertEquals(locale, sign, symbols(bar("3row", 5, locale = locale)).last())
        }
    }

    /** Read off a BlackBerry Passport, in keypad order. */
    @Test
    fun pageTwoHasThePassportsSymbols() {
        val typed = bar("3row", 6).keys.filter { it.scanCode > 0 }.sortedBy { it.scanCode }
        assertEquals("~`[]{}<>^%_÷±•\\|¤«»¥€£$¡¿·", typed.joinToString("") { it.code.toChar().toString() })
    }

    @Test
    fun aDownArrowClosesTheSymbolsOnBothPages() {
        for (element in listOf(5, 6)) {
            val close = bar("3row", element).keys.single { it.code == -3 }
            assertEquals(null, close.label)
            assertEquals("close_symbols_key", KeyboardIconSet.getIconName(close.iconId))
        }
    }

    @Test
    fun eachRowIsNinePercentOfTheScreen() {
        val nine = app.resources.displayMetrics.heightPixels * 0.09f
        for (element in listOf(0, 5, 6)) {
            val tops = bar("3row", element).keys.map { it.y }.distinct().sorted()
            assertEquals("rows of element $element", if (element == 0) 1 else 4, tops.size)
            tops.zipWithNext { a, b -> assertEquals("element $element", nine, (b - a).toFloat(), 1f) }
            assertEquals(nine, ThreeRowKeypad.rowHeight(app).toFloat(), 1f)
        }
    }

    private companion object {
        const val PROFILE_FIELD = "current"

        /** Page one in keypad order, up to the currency key. */
        const val PAGE_ONE = "0123()_-+=#456/:;'\"*789@&"
    }
}
