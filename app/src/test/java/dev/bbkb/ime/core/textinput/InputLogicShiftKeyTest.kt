package dev.bbkb.ime.core.textinput

import android.view.inputmethod.InputConnection
import com.blackberry.nuanceshim.NuanceSDK
import dev.bbkb.ime.core.BlackBerryIME
import dev.bbkb.ime.core.SymbolPageProvider
import dev.bbkb.ime.core.device.profile.DeviceProfile
import dev.bbkb.ime.core.device.state.PhysicalKeyboardStateTracker
import dev.bbkb.ime.core.engine.DictionaryLoader
import dev.bbkb.ime.core.engine.NuanceSDKManager
import dev.bbkb.ime.core.engine.learning.DynamicLearningManager
import dev.bbkb.ime.core.ime.UIUpdateHandler
import dev.bbkb.ime.core.keyevent.InputEvent
import dev.bbkb.ime.core.keyevent.InputSource
import dev.bbkb.ime.core.locale.SubtypeManager
import dev.bbkb.ime.core.settings.util.SettingsValues
import dev.bbkb.ime.core.suggestion.SuggestedWords
import dev.bbkb.ime.keyboard.KeyboardSwitcher
import dev.bbkb.ime.keyboard.auxbar.suggestions.SuggestionStripListener
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The Shift key and a picked word in [InputLogic]: an on-screen Shift asks for the predictions
 * again, a hardware one does not (it auto-repeats, and reports its changes through the tracker),
 * and a pick made under Shift spends it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, instrumentedPackages = ["com.blackberry.nuanceshim"])
class InputLogicShiftKeyTest {

    private lateinit var sdkStatic: MockedStatic<NuanceSDKManager>
    private lateinit var profileStatic: MockedStatic<DeviceProfile>
    private lateinit var subtypeStatic: MockedStatic<SubtypeManager>
    private lateinit var switcher: KeyboardSwitcher
    private lateinit var hardware: PhysicalKeyboardStateTracker
    private lateinit var settings: SettingsValues
    private lateinit var provider: SymbolPageProvider
    private lateinit var ui: UIUpdateHandler
    private lateinit var inputLogic: InputLogic

    @Before
    fun setUp() {
        sdkStatic = mockStatic(NuanceSDKManager::class.java)
        sdkStatic.`when`<NuanceSDK> { NuanceSDKManager.getInstance() }
            .thenReturn(mock(NuanceSDK::class.java))
        profileStatic = mockStatic(DeviceProfile::class.java)
        profileStatic.`when`<DeviceProfile> { DeviceProfile.current() }.thenReturn(mock(DeviceProfile::class.java))
        val subtypes = mock(SubtypeManager::class.java)
        `when`(subtypes.currentSubtypeLocale).thenReturn(Locale.US)
        subtypeStatic = mockStatic(SubtypeManager::class.java)
        subtypeStatic.`when`<SubtypeManager> { SubtypeManager.getInstance() }.thenReturn(subtypes)

        switcher = mock(KeyboardSwitcher::class.java)
        hardware = mock(PhysicalKeyboardStateTracker::class.java)
        provider = mock(SymbolPageProvider::class.java)
        ui = mock(UIUpdateHandler::class.java)
        val ime = mock(BlackBerryIME::class.java)
        val ic = mock(InputConnection::class.java)
        `when`(ime.currentInputConnection).thenReturn(ic)
        `when`(ime.getKeyboardSwitcher()).thenReturn(switcher)
        `when`(ime.getPhysicalKeyboardStateTracker()).thenReturn(hardware)
        `when`(ime.dynamicLearningManager).thenReturn(mock(DynamicLearningManager::class.java))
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

    private fun shiftKey(source: InputSource, repeat: Boolean = false) = inputLogic.processInputEvent(
        settings, InputEvent.createKeyPress(-1, -1, 0, 0, 0L, repeat), provider, source, 0, ui
    )

    @Test
    fun onScreenShift_withNothingTyped_asksForThePredictionsAgain() {
        assertTrue(shiftKey(InputSource.SOFTWARE).shouldUpdateSuggestions())
    }

    @Test
    fun hardwareShift_doesNotAsk_pressOrRepeat() {
        assertFalse(shiftKey(InputSource.HARDWARE).shouldUpdateSuggestions())
        assertFalse(shiftKey(InputSource.HARDWARE, repeat = true).shouldUpdateSuggestions())
    }

    private fun pick(word: String) = inputLogic.handleManualPick(
        settings, SuggestedWords.SuggestedWordInfo(word, 0, 0, null, -1, -1, null),
        provider, 0, ui, InputSource.SOFTWARE
    )

    @Test
    fun pickUnderShift_spendsTheShift() {
        `when`(hardware.wordShiftMode()).thenReturn(1)
        pick("Have")
        verify(hardware).spendShiftOnPickedWord()
    }

    @Test
    fun pickWithoutShift_leavesTheKeyboardAlone() {
        pick("have")
        verify(hardware, never()).spendShiftOnPickedWord()
    }

    @Test
    fun pickInCapsLock_keepsTheLock() {
        `when`(hardware.wordShiftMode()).thenReturn(3)
        pick("HAVE")
        verify(hardware, never()).spendShiftOnPickedWord()
    }
}
