package dev.bbkb.ime.keyboard

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.test.core.app.ApplicationProvider
import com.blackberry.nuanceshim.Xt9KdbVariant
import dev.bbkb.ime.core.engine.EngineThreads
import dev.bbkb.ime.core.layout.DrawnKeyboard
import dev.bbkb.ime.core.layout.LetterLayout
import dev.bbkb.ime.core.layout.LetterLayoutChoice
import dev.bbkb.ime.core.layout.LetterLayoutEngineSync
import dev.bbkb.ime.core.layout.LetterLayoutKdb
import dev.bbkb.ime.core.layout.LetterLayoutRegistry
import dev.bbkb.ime.core.locale.ResourceLocaleUtils
import dev.bbkb.ime.core.locale.RichInputMethodManager
import dev.bbkb.ime.core.locale.SubtypeManager
import dev.bbkb.ime.core.settings.PrefsManager
import dev.bbkb.ime.keyboard.inputboard.BoardKeyboardFactory
import dev.bbkb.ime.keyboard.inputboard.emoji.EmojiTestEnv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The engine decodes swipes with the letters drawn on screen, through the real path
 * `KeyboardSwitcher.syncKeyboardLayout` -> engine thread -> [LetterLayoutEngineSync] -> [Xt9KdbVariant]
 * (native registry recorded). `NuanceSDK` loads the native library, so [engineSide] stands in for the
 * line of its `syncKeyboardLayout` that hands the sync over. Checks the letters of the selected map, not
 * just that one was selected: a map one layout behind is selected just the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnScreenMapFollowsDrawnKeyboardTest {

    private class Recorder : Xt9KdbVariant.NativeBridge {
        val files: MutableMap<String, ByteArray> = Collections.synchronizedMap(LinkedHashMap())
        override fun register(variant: String, xml: ByteArray): Int {
            val ids = LetterLayoutKdb.engineIds(String(xml, Charsets.UTF_8)) ?: return -1
            files["$variant ${ids.first}/${ids.second}"] = xml
            return 0
        }
        override fun setVariant(variant: String) = Unit
    }

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val switcher get() = KeyboardSwitcher.getInstance()
    private val fields = listOf("keyboardBuilder", "mainKeyboardView", "subtypeManager")
    private lateinit var before: Map<String, Any?>
    private val native = Recorder()

    private val english: InputMethodSubtype = InputMethodSubtype.InputMethodSubtypeBuilder()
        .setSubtypeLocale("en_US")
        .setSubtypeMode("keyboard")
        .setSubtypeExtraValue("KeyboardLayoutSet=qwerty")
        .setIsAsciiCapable(true)
        .build()

    @Before
    fun setUp() {
        ResourceLocaleUtils.reinit(app)
        RichInputMethodManager.init(app)
        EmojiTestEnv.useSettings(EmojiTestEnv.settings())
        KeyboardBuilder.clearKeyboardCache()
        before = fields.associateWith { ReflectionHelpers.getField<Any?>(switcher, it) }
        EngineThreads.setInlineForTests(false)
        Xt9KdbVariant.setNativeBridgeForTest(native)
        LetterLayoutEngineSync.setInstanceForTest(null)
        LetterLayoutEngineSync.start(app)
        Xt9KdbVariant.apply(app, "")
        Xt9KdbVariant.awaitReady(5000)
    }

    @After
    fun tearDown() {
        settle()
        before.forEach { (name, value) -> ReflectionHelpers.setField(switcher, name, value) }
        LetterLayoutEngineSync.setInstanceForTest(null)
        Xt9KdbVariant.setNativeBridgeForTest(null)
        KeyboardBuilder.clearKeyboardCache()
        PrefsManager.getPrefs(app).edit().clear().commit()
        LetterLayoutRegistry.invalidate()
    }

    /** Waits for the engine thread to run what was posted, then for the registration thread. */
    private fun settle() {
        val done = CountDownLatch(1)
        EngineThreads.engineHandler().post { done.countDown() }
        assertTrue("engine thread did not drain", done.await(10, TimeUnit.SECONDS))
        Xt9KdbVariant.awaitReady(5000)
    }

    private fun builder(): KeyboardBuilder {
        val editor = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        return KeyboardBuilder.Builder(BoardKeyboardFactory.themedContext(app), editor)
            .setKeyboardGeometry(1080, 900)
            .setSubtype(english)
            .useChosenLetterLayout()
            .build()
    }

    /** Shows the English on-screen keyboard with the current layout choice and syncs it, as startInput does. */
    private fun show(readable: Boolean = true) {
        val builder = builder()
        val view = Mockito.mock(MainKeyboardView::class.java)
        Mockito.`when`(view.keyboard).thenReturn(builder.getKeyboardForShift(0, false))
        Mockito.`when`(view.isShown).thenReturn(true)
        Mockito.`when`(view.width).thenReturn(1080)
        Mockito.`when`(view.height).thenReturn(900)
        ReflectionHelpers.setField(switcher, "keyboardBuilder", if (readable) builder else null)
        ReflectionHelpers.setField(switcher, "mainKeyboardView", view)
        ReflectionHelpers.setField(switcher, "subtypeManager", SubtypeManager.getInstance())
        switcher.syncKeyboardLayout()
        engineSide()
    }

    /** What `NuanceSDK.syncKeyboardLayout` does first, on the engine thread, for the sync just posted. */
    private fun engineSide() {
        val sync = ReflectionHelpers.getStaticField<Any>(KeyboardSwitcher::class.java, "sLastLayoutSync")
        val isPkb = !ReflectionHelpers.getField<Boolean>(sync, "vkbSync")
        val drawn = ReflectionHelpers.getField<DrawnKeyboard?>(sync, "drawn")
        EngineThreads.engineHandler().post { LetterLayoutEngineSync.beforeEngineLayoutSync(isPkb, drawn) }
    }

    private fun choose(id: String) = LetterLayoutChoice.choose(app, "en", LetterLayout.Target.VKB, id)

    /** The letters of the English on-screen map the engine has selected, by QWERTY key position. */
    private fun engineLetters(): String {
        val variant = Xt9KdbVariant.applied() ?: return "(nothing selected)"
        // No registered on-screen file for English in the selected variant: the native side falls back to the shipped one.
        val xml = native.files["$variant 9/1"] ?: app.assets.open("kdb/qwerty_vkb.xml").use { it.readBytes() }
        val byCode = LetterLayoutKdb.lettersByKeyCode(String(xml, Charsets.UTF_8), LetterLayoutKdb.Template.VKB)
        return listOf("QWERTYUIOP", "ASDFGHJKL;", "ZXCVBNM").joinToString("|") { row ->
            row.mapNotNull { c ->
                val code = if (c == ';') KeyEvent.KEYCODE_SEMICOLON else KeyEvent.KEYCODE_A + (c - 'A')
                byCode[code]?.let { String(Character.toChars(it)) }
            }.joinToString("")
        }
    }

    private val qwerty = "qwertyuiop|asdfghjkl|zxcvbnm"
    private val colemak = "qwfpgjluy;|arstdhneio|zxcvbkm"

    @Test
    fun aFreshProcess_getsTheLettersOfTheChosenLayout() {
        PrefsManager.getPrefs(app).edit()
            .putString(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB), "colemak").commit()
        show()
        settle()
        assertEquals(colemak, engineLetters())
    }

    @Test
    fun aFreshProcess_plainQwerty_getsQwerty() {
        show()
        settle()
        assertEquals(qwerty, engineLetters())
    }

    @Test
    fun changesInSettings_withoutARestart_areFollowed() {
        show(); settle()
        choose("colemak"); settle()
        show(); settle()
        assertEquals("after QWERTY -> Colemak", colemak, engineLetters())
        choose("dvorak"); settle()
        show(); settle()
        assertTrue("after Colemak -> Dvorak: ${engineLetters()}", engineLetters().contains("pyfgcrl|aoeuidhtns"))
        choose(""); settle()
        show(); settle()
        assertEquals("after Dvorak -> QWERTY", qwerty, engineLetters())
    }

    @Test
    fun twoSyncsQueuedBeforeTheFirstRuns_endOnTheSecondKeyboard() {
        show(); settle()
        val gate = CountDownLatch(1)
        EngineThreads.engineHandler().post { gate.await(10, TimeUnit.SECONDS) }
        PrefsManager.getPrefs(app).edit()
            .putString(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB), "colemak").commit()
        LetterLayoutChoice.invalidate()
        show()
        PrefsManager.getPrefs(app).edit()
            .putString(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB), "dvorak").commit()
        LetterLayoutChoice.invalidate()
        show()
        gate.countDown()
        settle()
        assertTrue("ends on Dvorak: ${engineLetters()}", engineLetters().contains("pyfgcrl|aoeuidhtns"))
    }

    @Test
    fun aFailedRead_doesNotReuseAnotherKeyboardsLetters() {
        PrefsManager.getPrefs(app).edit()
            .putString(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB), "colemak").commit()
        show(); settle()
        PrefsManager.getPrefs(app).edit().remove(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB)).commit()
        LetterLayoutChoice.invalidate()
        show(readable = false); settle()
        assertTrue("a QWERTY keyboard must not be decoded as Colemak: ${engineLetters()}", engineLetters() != colemak)
    }

    @Test
    fun aResyncAfterALanguageLoad_keepsTheDrawnKeyboardsLetters() {
        PrefsManager.getPrefs(app).edit()
            .putString(LetterLayoutChoice.prefKey("en", LetterLayout.Target.VKB), "colemak").commit()
        show(); settle()
        KeyboardSwitcher.resyncLayoutAfterLanguageLoad()
        engineSide()
        settle()
        assertEquals(colemak, engineLetters())
    }
}
