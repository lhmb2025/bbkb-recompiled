package dev.bbkb.ime.core.textinput

import android.view.inputmethod.InputConnection
import com.blackberry.nuanceshim.NuanceSDK
import dev.bbkb.ime.core.BlackBerryIME
import dev.bbkb.ime.core.device.profile.DeviceProfile
import dev.bbkb.ime.core.device.state.PhysicalKeyboardStateTracker
import dev.bbkb.ime.core.engine.DictionaryLoader
import dev.bbkb.ime.core.engine.NuanceSDKManager
import dev.bbkb.ime.core.locale.SubtypeManager
import dev.bbkb.ime.core.settings.util.SettingsValues
import dev.bbkb.ime.keyboard.KeyboardSwitcher
import dev.bbkb.ime.keyboard.auxbar.suggestions.SuggestionStripListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * [InputLogic.getShiftState] is the shift state predictions and picked or swiped words are cased
 * by. The user's Shift or caps lock must reach it from the hardware keyboard and from the
 * on-screen one, but only on the letter keyboard of a language that has capitals.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, instrumentedPackages = ["com.blackberry.nuanceshim"])
class InputLogicShiftStateTest {

    private lateinit var sdkStatic: MockedStatic<NuanceSDKManager>
    private lateinit var profileStatic: MockedStatic<DeviceProfile>
    private lateinit var subtypeStatic: MockedStatic<SubtypeManager>
    private lateinit var subtypes: SubtypeManager
    private lateinit var switcher: KeyboardSwitcher
    private lateinit var hardware: PhysicalKeyboardStateTracker
    private lateinit var settings: SettingsValues
    private lateinit var inputLogic: InputLogic

    @Before
    fun setUp() {
        sdkStatic = mockStatic(NuanceSDKManager::class.java)
        sdkStatic.`when`<NuanceSDK> { NuanceSDKManager.getInstance() }
            .thenReturn(mock(NuanceSDK::class.java))
        profileStatic = mockStatic(DeviceProfile::class.java)
        onScreenKeyboardVisible(false)
        subtypes = mock(SubtypeManager::class.java)
        `when`(subtypes.currentSubtypeLocale).thenReturn(Locale.US)
        subtypeStatic = mockStatic(SubtypeManager::class.java)
        subtypeStatic.`when`<SubtypeManager> { SubtypeManager.getInstance() }.thenReturn(subtypes)

        switcher = mock(KeyboardSwitcher::class.java)
        hardware = mock(PhysicalKeyboardStateTracker::class.java)
        val ime = mock(BlackBerryIME::class.java)
        val ic = mock(InputConnection::class.java)
        `when`(ime.currentInputConnection).thenReturn(ic)
        `when`(ime.getKeyboardSwitcher()).thenReturn(switcher)
        `when`(ime.getPhysicalKeyboardStateTracker()).thenReturn(hardware)
        `when`(ic.getTextBeforeCursor(anyInt(), anyInt())).thenReturn("")
        `when`(ic.getTextAfterCursor(anyInt(), anyInt())).thenReturn("")
        settings = mock(SettingsValues::class.java)
        inputLogic = InputLogic(
            ime,
            mock(SuggestionStripListener::class.java),
            mock(DictionaryLoader::class.java)
        )
    }

    @After
    fun tearDown() {
        subtypeStatic.close()
        profileStatic.close()
        sdkStatic.close()
    }

    private fun onScreenKeyboardVisible(visible: Boolean) {
        profileStatic.`when`<Boolean> { DeviceProfile.isOnScreenTypingKeyboardVisible() }.thenReturn(visible)
    }

    private fun shiftState(): Int = inputLogic.getShiftState(settings, 0)

    @Test
    fun noShift_isUnshifted() {
        assertEquals(0, shiftState())
    }

    @Test
    fun hardwareShift_isKept() {
        `when`(hardware.wordShiftMode()).thenReturn(1)
        assertEquals(1, shiftState())
    }

    @Test
    fun hardwareCapsLock_isKept() {
        `when`(hardware.wordShiftMode()).thenReturn(3)
        assertEquals(3, shiftState())
    }

    @Test
    fun onScreenShift_isKept_whileThatKeyboardShows() {
        onScreenKeyboardVisible(true)
        `when`(switcher.symbolPageOrder).thenReturn(1)
        assertEquals(1, shiftState())
    }

    @Test
    fun onScreenCapsLock_isKept_whileThatKeyboardShows() {
        onScreenKeyboardVisible(true)
        `when`(switcher.symbolPageOrder).thenReturn(3)
        assertEquals(3, shiftState())
    }

    @Test
    fun onScreenShift_isIgnored_whileThatKeyboardIsHidden() {
        `when`(switcher.symbolPageOrder).thenReturn(1)
        assertEquals(0, shiftState())
    }

    @Test
    fun capsLockOnEitherKeyboard_outranksShiftOnTheOther() {
        onScreenKeyboardVisible(true)
        `when`(switcher.symbolPageOrder).thenReturn(1)
        `when`(hardware.wordShiftMode()).thenReturn(3)
        assertEquals(3, shiftState())
    }

    @Test
    fun onASymbolBoard_shiftIsAPageTurn_notACapital() {
        onScreenKeyboardVisible(true)
        `when`(switcher.isInSymbolMode).thenReturn(true)
        `when`(switcher.symbolPageOrder).thenReturn(1)
        `when`(hardware.wordShiftMode()).thenReturn(1)
        assertEquals(0, shiftState())
    }

    @Test
    fun aLanguageWithoutCapitals_takesNoShift() {
        `when`(subtypes.currentSubtypeLocale).thenReturn(Locale.JAPANESE)
        `when`(hardware.wordShiftMode()).thenReturn(1)
        assertEquals(0, shiftState())
    }
}
