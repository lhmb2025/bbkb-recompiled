package dev.bbkb.ime.harness

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.core.KeyboardLayoutCallback
import dev.bbkb.ime.core.device.detection.KeyEventDeviceClassifier
import dev.bbkb.ime.core.device.state.PhysicalKeyboardStateTracker
import dev.bbkb.ime.core.keyevent.InputEvent
import dev.bbkb.ime.core.keyevent.MultitapEventHandler
import dev.bbkb.ime.core.layout.LetterLayout
import dev.bbkb.ime.core.layout.LetterLayoutRegistry
import dev.bbkb.ime.core.layout.PhysicalKeyResolver
import dev.bbkb.ime.core.settings.util.SettingsManager
import dev.bbkb.ime.core.settings.util.SettingsValues
import dev.bbkb.ime.core.keyevent.InputSource
import dev.bbkb.ime.keyboard.KeyboardSwitcher
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The shipped `de-umlaut` layout, chosen for German, typed through [MultitapEventHandler] and the
 * real text pipeline, on a phone whose built-in double taps are off (a BlackBerry).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], instrumentedPackages = ["com.blackberry.nuanceshim"])
class ChosenLayoutDoubleTapTest {

    private lateinit var h: PipelineHarness
    private lateinit var handler: MultitapEventHandler
    private lateinit var settings: SettingsValues
    private lateinit var classifierStatic: MockedStatic<KeyEventDeviceClassifier>
    private lateinit var switcherStatic: MockedStatic<KeyboardSwitcher>
    private lateinit var saved: PhysicalKeyResolver.Snapshot
    private lateinit var settingsManager: SettingsManager
    private val tracker = mock(PhysicalKeyboardStateTracker::class.java)

    private var chosen: LetterLayout? = null

    @Before
    fun setUp() {
        saved = PhysicalKeyResolver.Snapshot()
        h = PipelineHarness()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = LetterLayoutRegistry(context)
        chosen = registry.builtIn("de-umlaut")
        assertNotNull(chosen)
        PhysicalKeyResolver.chosenLayoutSource = { language -> chosen?.takeIf { language == "de" } }
        PhysicalKeyResolver.builtIns = PhysicalKeyResolver.RegistryBuiltIns(registry)
        PhysicalKeyResolver.localeSource = { Locale.GERMANY }
        PhysicalKeyResolver.additionalLocalesSource = { null }
        PhysicalKeyResolver.keypadLayoutSource = { "qwertz" }
        PhysicalKeyResolver.keypadTypeSource = { "3row" }
        PhysicalKeyResolver.layoutSetSource = { "qwertz" }
        PhysicalKeyResolver.keypadLettersSource = { _ -> false }
        PhysicalKeyResolver.currencySettingSource = { "" }
        PhysicalKeyResolver.zeroKeySource = { "0" }

        classifierStatic = mockStatic(KeyEventDeviceClassifier::class.java)
        val classifier = mock(KeyEventDeviceClassifier::class.java)
        `when`(classifier.isPhysicalKeyboardEvent(any())).thenReturn(true)
        classifierStatic.`when`<KeyEventDeviceClassifier> { KeyEventDeviceClassifier.getInstance() }.thenReturn(classifier)
        switcherStatic = mockStatic(KeyboardSwitcher::class.java)
        val switcher = mock(KeyboardSwitcher::class.java)
        switcherStatic.`when`<KeyboardSwitcher> { KeyboardSwitcher.getInstance() }.thenReturn(switcher)

        settingsManager = mock(SettingsManager::class.java)
        `when`(h.ime.getSettingsManager()).thenReturn(settingsManager)
        useSettings("shouldShowLxxButton" to true)
        editorType(InputType.TYPE_CLASS_TEXT)
        handler = MultitapEventHandler(h.ime, object : KeyboardLayoutCallback {
            override fun getKeyLabelForKeyEvent(e: KeyEvent?): String = ""
            override fun getMoreKeysForKey(baseCharacter: String?): Array<String>? = null
            override fun getMoreKeysForKeyByStyle(baseCharacter: String?): Array<String>? =
                PhysicalKeyResolver.multitap(baseCharacter)
        })
        `when`(h.ime.getSymbolPageProvider()).thenReturn(tracker)
        `when`(h.ime.getMultitapEventHandler()).thenReturn(handler)
        `when`(h.ime.commitTouchEventText()).thenAnswer { h.inputLogic.commitTouchEventText() }
        h.startSession()
    }

    @After
    fun tearDown() {
        saved.restore()
        switcherStatic.close()
        classifierStatic.close()
        h.close()
        LetterLayoutRegistry.invalidate()
    }

    private fun useSettings(vararg values: Pair<String, Any?>) {
        settings = h.settingsWith("locale" to Locale.GERMANY, *values)
        `when`(settingsManager.settingsValues).thenReturn(settings)
    }

    private fun editorType(type: Int) {
        `when`(h.ime.currentInputEditorInfo).thenReturn(EditorInfo().apply { inputType = type })
    }

    private fun event(keyCode: Int, meta: Int = 0, repeat: Int = 0) =
        KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeat, meta, 1, 0)

    private fun interpret(keyCode: Int, meta: Int = 0, repeat: Int = 0) =
        handler.interpretKeyCharacter(event(keyCode, meta, repeat), meta)

    /** One key press as KeyEventConverter and KeyEventProcessor pass it on. */
    private fun press(keyCode: Int, meta: Int = 0, repeat: Int = 0) {
        val it = interpret(keyCode, meta, repeat)
        val input = if (it != null) {
            InputEvent.createModifierKeyEvent(it.codePoint, keyCode, null, repeat != 0, it.isShiftLocked, 0L)
        } else {
            val typed = PhysicalKeyResolver.letter(event(keyCode, meta, repeat), meta)
                .takeIf { c -> c != 0 } ?: event(keyCode, meta, repeat).getUnicodeChar(meta)
            InputEvent.createHardwareKeyPressEx(typed, keyCode, null, repeat != 0, 0L, false)
        }
        handler.onInputEvent(input)
        h.inputLogic.processInputEvent(settings, input, tracker, InputSource.HARDWARE, 0, h.uiHandler)
    }

    private fun type(keys: String) = keys.forEach {
        press(KeyEvent.keyCodeFromString("KEYCODE_${it.uppercase()}"), if (it.isUpperCase()) SHIFT else 0)
    }

    private fun pause() = handler.commitMultitap()

    private fun text() = h.editor.getText()

    @Test
    fun aSecondTapReplacesTheLetter_andAThirdGivesItBack() {
        type("a")
        assertEquals("a", text())
        type("a")
        assertEquals("ä", text())
        type("a")
        assertEquals("a", text())
    }

    @Test
    fun allFourLetters_insideWords() {
        type("fuur")
        assertEquals("für", text())
        h.fourCopies().assertConsistent()
        type("oo")
        assertEquals("fürö", text())
        type("ss")
        assertEquals("füröß", text())
        type("aa")
        assertEquals("fürößä", text())
        h.fourCopies().assertConsistent()
    }

    @Test
    fun differentCyclingLettersInARowAreAllKept() {
        type("saus")
        assertEquals("saus", text())
    }

    @Test
    fun afterThePause_theLetterDoubles() {
        type("das")
        pause()
        type("s")
        assertEquals("dass", text())
    }

    @Test
    fun theFirstTapDecidesTheCase() {
        type("Aa")
        assertEquals("Ä", text())
        pause()
        type("OO")
        assertEquals("ÄÖ", text())
    }

    @Test
    fun atTheStartOfASentenceTheFirstTapIsCapitalized() {
        `when`(h.ime.isShiftChording()).thenReturn(true)
        editorType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        useSettings("shouldShowLxxButton" to true, "isAutoCapsEnabled" to true)
        type("aa")
        assertEquals("Ä", text())
        type("s")
        assertEquals("Äs", text())
    }

    @Test
    fun aCapitalSNeverCycles_soNoLetterIsLost() {
        type("SS")
        assertEquals("SS", text())
        assertArrayEquals(emptyArray<String>(), PhysicalKeyResolver.chosenMultitap("S"))
    }

    @Test
    fun aLowerThenACapitalSAreBothTyped() {
        type("sS")
        assertEquals("sS", text())
    }

    @Test
    fun aHeldKeyDoesNotCycle() {
        type("a")
        assertNull(interpret(KeyEvent.KEYCODE_A, repeat = 1))
        assertNull(interpret(KeyEvent.KEYCODE_A, repeat = 2))
    }

    @Test
    fun altAndTheSameKeyIsNotASecondTap() {
        type("a")
        assertNull(interpret(KeyEvent.KEYCODE_A, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON))
        assertEquals(false, handler.isMultitapInProgress)
    }

    @Test
    fun whereBuiltInSequencesAreOn_theChosenLayoutKeepsItsOwnRules() {
        org.robolectric.util.ReflectionHelpers.setField(handler, "altMultitapSupported", true)
        type("aaSS")
        assertEquals("äSS", text())
        assertNull(interpret(KeyEvent.KEYCODE_A, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON))
        assertNull(interpret(KeyEvent.KEYCODE_A, repeat = 1))
    }

    @Test
    fun builtInSequencesStillCycleAsBefore() {
        chosen = null
        PhysicalKeyResolver.localeSource = { Locale("ru") }
        PhysicalKeyResolver.layoutSetSource = { "east_slavic" }
        assertNull("off on a BlackBerry", interpret(KeyEvent.KEYCODE_Q))
        org.robolectric.util.ReflectionHelpers.setField(handler, "altMultitapSupported", true)
        type("qq")
        assertEquals("ё", text())
        type("q")
        assertEquals("й", text())
    }

    @Test
    fun aPasswordFieldAndAFieldThatComposesNoWordsTypePlainLetters() {
        editorType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertNull(interpret(KeyEvent.KEYCODE_S))
        editorType(InputType.TYPE_CLASS_TEXT)
        useSettings("shouldShowLxxButton" to false)
        assertNull(interpret(KeyEvent.KEYCODE_S))
        type("passaas")
        assertEquals("passaas", text())
    }

    @Test
    fun withTheCursorInsideTheWordLettersArePlain() {
        type("abc")
        h.inputLogic.mComposingTracker.setComposingCursorPosition(1)
        assertNull(interpret(KeyEvent.KEYCODE_A))
    }

    @Test
    fun withoutTheChoiceNothingCycles() {
        chosen = null
        type("aass")
        assertEquals("aass", text())
    }

    private companion object {
        const val SHIFT = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    }
}
