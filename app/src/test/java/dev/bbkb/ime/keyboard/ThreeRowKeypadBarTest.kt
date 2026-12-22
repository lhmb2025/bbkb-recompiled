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

    private fun bar(keypadType: String): Keyboard {
        DeviceProfile.installForTest(
            DeviceCapabilities.forShape(DeviceCapabilities.DetectedDeviceType.PKB, true, false, false, "qwerty", keypadType),
        )
        KeyboardBuilder.clearKeyboardCache()
        val subtype = InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale("en_US")
            .setSubtypeMode("keyboard").setSubtypeExtraValue("KeyboardLayoutSet=qwerty").build()
        val editor = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        return KeyboardBuilder.Builder(BoardKeyboardFactory.themedContext(app), editor)
            .setKeyboardGeometry(1080, 900).setSubtype(subtype).build().getKeyboardForShift(0, true)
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

    private companion object {
        const val PROFILE_FIELD = "current"
    }
}
