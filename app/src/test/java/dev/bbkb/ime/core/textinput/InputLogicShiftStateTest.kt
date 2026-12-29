package dev.bbkb.ime.core.textinput

import android.view.inputmethod.InputConnection
import com.blackberry.nuanceshim.NuanceSDK
import dev.bbkb.ime.core.BlackBerryIME
import dev.bbkb.ime.core.device.profile.DeviceProfile
import dev.bbkb.ime.core.engine.DictionaryLoader
import dev.bbkb.ime.core.engine.NuanceSDKManager
import dev.bbkb.ime.core.locale.SubtypeManager
import dev.bbkb.ime.core.settings.util.SettingsValues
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

/**
 * [InputLogic.getShiftState] is the shift state predictions and swiped words are cased by. A
 * Shift or caps lock set on the on-screen keyboard must reach it; a hardware keyboard's must not.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, instrumentedPackages = ["com.blackberry.nuanceshim"])
class InputLogicShiftStateTest {

    private lateinit var sdkStatic: MockedStatic<NuanceSDKManager>
    private lateinit var profileStatic: MockedStatic<DeviceProfile>
    private lateinit var subtypeStatic: MockedStatic<SubtypeManager>
    private lateinit var profile: DeviceProfile
    private lateinit var settings: SettingsValues
    private lateinit var inputLogic: InputLogic

    @Before
    fun setUp() {
        sdkStatic = mockStatic(NuanceSDKManager::class.java)
        sdkStatic.`when`<NuanceSDK> { NuanceSDKManager.getInstance() }
            .thenReturn(mock(NuanceSDK::class.java))
        profile = mock(DeviceProfile::class.java)
        profileStatic = mockStatic(DeviceProfile::class.java)
        profileStatic.`when`<DeviceProfile> { DeviceProfile.current() }.thenReturn(profile)
        subtypeStatic = mockStatic(SubtypeManager::class.java)
        subtypeStatic.`when`<SubtypeManager> { SubtypeManager.getInstance() }
            .thenReturn(mock(SubtypeManager::class.java))

        val ime = mock(BlackBerryIME::class.java)
        val ic = mock(InputConnection::class.java)
        `when`(ime.currentInputConnection).thenReturn(ic)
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

    @Test
    fun onScreenShift_isKept() {
        `when`(profile.hasShiftedSymbolKeyboard()).thenReturn(false)
        assertEquals(1, inputLogic.getShiftState(settings, 1))
    }

    @Test
    fun onScreenCapsLock_isKept() {
        `when`(profile.hasShiftedSymbolKeyboard()).thenReturn(false)
        assertEquals(3, inputLogic.getShiftState(settings, 3))
    }

    @Test
    fun onScreenNoShift_staysUnshiftedWithoutAutomaticCapitals() {
        `when`(profile.hasShiftedSymbolKeyboard()).thenReturn(false)
        assertEquals(0, inputLogic.getShiftState(settings, 0))
    }

    @Test
    fun hardwareKeyboardShift_isNotUsed() {
        `when`(profile.hasShiftedSymbolKeyboard()).thenReturn(true)
        assertEquals(0, inputLogic.getShiftState(settings, 1))
        assertEquals(0, inputLogic.getShiftState(settings, 3))
    }
}
