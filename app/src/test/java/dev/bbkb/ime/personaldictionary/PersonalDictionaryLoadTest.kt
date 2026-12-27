package dev.bbkb.ime.personaldictionary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.core.locale.ResourceLocaleUtils
import dev.bbkb.ime.personaldictionary.storage.DefaultWSLoader
import dev.bbkb.ime.personaldictionary.sync.AudSyncer
import dev.bbkb.ime.personaldictionary.util.CompletionListener
import com.blackberry.nuanceshim.NuanceSDK
import org.junit.After
import org.junit.Assume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The on-disk personal words, shortcuts and deleted built-ins come back on load. The loaded flag
 * is set only after everything is in, so the load path's adds must not check it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], instrumentedPackages = ["com.blackberry.nuanceshim"])
class PersonalDictionaryLoadTest {

    private lateinit var context: Context
    private lateinit var pdu: PersonalDictionaryUtil
    private lateinit var provider: FakeUserDictionaryProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = FakeUserDictionaryProvider()
        provider.attachInfo(context, null)
        ShadowContentResolver.registerProviderInternal("user_dictionary", provider)
        DefaultWSLoader.invalidateCache()
        pduDir().deleteRecursively()
        pduDir().mkdirs()
        File(pduDir(), PersonalDictionaryConstants.PERSONAL_WORDS_FILE).writeText(
            """[{"version":1,"autoCapsEnabled":false,"locale":"en_US","word":"politicus"},""" +
                """{"version":1,"autoCapsEnabled":false,"locale":"en_US","word":"viewshed"}]"""
        )
        pdu = PersonalDictionaryUtil.getInstance(
            context, context.filesDir.absolutePath, "substitution_macros", mock(NuanceSDK::class.java)
        )
    }

    @After
    fun tearDown() {
        if (this::pdu.isInitialized) pdu.shutDown(true)
        AudSyncer.getInstance().shutDown(true)
        pduDir().deleteRecursively()
    }

    private fun pduDir() = File(context.filesDir, "dev.bbkb.ime.basl.pdu")

    @Test
    fun personalWordsOnDiskAreInMemoryAfterLoad() {
        val loaded = CountDownLatch(1)
        pdu.load(listOf(Locale.US), CompletionListener { loaded.countDown() }, false, false)
        assertTrue("PDU load never completed", loaded.await(15, TimeUnit.SECONDS))

        val words = pdu.personalDictionary.keys
        assertEquals("both on-disk words must be loaded: $words", setOf("politicus", "viewshed"), words)
    }

    /**
     * A bad entry is skipped and the rest of the file loads. The escapes are Gson's HTML-safe
     * ones (< > & = '), which existing files contain.
     */
    @Test
    fun aBadEntryIsSkippedAndTheRestOfTheFileLoads() {
        File(pduDir(), PersonalDictionaryConstants.PERSONAL_WORDS_FILE).writeText(
            """[{"version":1,"autoCapsEnabled":false,"locale":"en_US","word":"politicus"},""" +
                """{"version":1,"autoCapsEnabled":false,"locale":"en_US","word":""},null,"stray",""" +
                """{"version":1,"autoCapsEnabled":false,"locale":"en_US"},""" +
                """{"version":1,"autoCapsEnabled":false,"locale":"en_US","word":"o\u0027neill\u003d"}]"""
        )
        File(pduDir(), PersonalDictionaryConstants.WORD_SUBSTITUTION_FILE).writeText(
            """[{"key":"zzone","type":"USER","version":16,"autoCapsEnabled":false,"locale":"all","word":"a \u003c b \u0026 c"},""" +
                """{"key":"zzbad","type":"NOT_A_TYPE","version":16,"autoCapsEnabled":false,"locale":"all","word":"x"},""" +
                """{"key":"zztwo","type":"USER","version":16,"autoCapsEnabled":true,"locale":"all","word":"two"}]"""
        )
        load(listOf(Locale.US))

        assertEquals(setOf("politicus", "o'neill="), pdu.personalDictionary.keys)
        assertEquals(setOf("zzone", "zztwo"), shortcuts())
        assertEquals("a < b & c", pdu.getWordSubstitutions()["zzone"]?.word)
        assertEquals(true, pdu.getWordSubstitutions()["zztwo"]?.isAutoCapsEnabled)
    }

    /** A built-in shortcut the user deleted stays deleted after a restart. */
    @Test
    fun aDeletedBuiltInShortcutStaysDeletedAfterALoad() {
        load(listOf(Locale.US))
        assertTrue("bb is a built-in shortcut", pdu.getWordSubstitutions().containsKey("bb"))
        pdu.shutDown(true)
        AudSyncer.getInstance().shutDown(true)
        DefaultWSLoader.invalidateCache()

        File(pduDir(), PersonalDictionaryConstants.DELETED_SUBSTITUTIONS_FILE).writeText(
            """[{"key":"bb","type":"DEFAULT","version":16,"autoCapsEnabled":false,"locale":"all","word":"BlackBerry"}]"""
        )
        pdu = PersonalDictionaryUtil.getInstance(
            context, context.filesDir.absolutePath, "substitution_macros", mock(NuanceSDK::class.java)
        )
        load(listOf(Locale.US))

        assertEquals(null, pdu.getWordSubstitutions()["bb"])
    }

    @Test
    fun aFileThatIsNotAJsonArrayLoadsNothingAndDoesNotFail() {
        File(pduDir(), PersonalDictionaryConstants.PERSONAL_WORDS_FILE).writeText("""{"word":"x"}""")
        File(pduDir(), PersonalDictionaryConstants.WORD_SUBSTITUTION_FILE).writeText("[ truncated")
        load(listOf(Locale.US))

        assertEquals(emptySet<String>(), pdu.personalDictionary.keys)
        assertEquals(emptySet<String>(), shortcuts())
    }

    /** One user shortcut per language, plus one saved for all languages. */
    private fun writeShortcuts() {
        fun ws(locale: String, key: String) =
            """{"key":"$key","type":"USER","version":16,"word":"$key word","locale":"$locale","autoCapsEnabled":false}"""
        File(pduDir(), PersonalDictionaryConstants.WORD_SUBSTITUTION_FILE).writeText(
            "[" + listOf(
                ws("en_US", "zzen"),
                ws("de", "zzde"),
                ws("fr", "zzfr"),
                ws(PersonalDictionaryConstants.LOCALE_ALL, "zzall"),
            ).joinToString(",") + "]"
        )
    }

    /** [onLoaded] runs in the completion callback, before the built-ins are copied into AUD. */
    private fun load(locales: List<Locale>, onLoaded: () -> Unit = {}) {
        val loaded = CountDownLatch(1)
        pdu.load(locales, CompletionListener { success ->
            if (success) onLoaded()
            loaded.countDown()
        }, false, false)
        assertTrue("PDU load never completed", loaded.await(15, TimeUnit.SECONDS))
    }

    private fun shortcuts() = pdu.getWordSubstitutions().keys.filter { it.startsWith("zz") }.toSet()

    /**
     * An earlier build copied built-ins into AUD, where "mynumber" (removed) and "myver" (now
     * expanded and kept out of AUD) came back as user shortcuts typing "%p" and "%V". Only exact
     * copies go; a user's own row with the same tag stays.
     */
    @Test
    fun theRetiredBuiltInShortcutsAreRemovedFromTheSystemDictionary() {
        provider.seed(FakeUserDictionaryProvider.Row("en_US", "mynumber", "%p"))
        provider.seed(FakeUserDictionaryProvider.Row("en_US", "myver", "%V"))
        provider.seed(FakeUserDictionaryProvider.Row("de_DE", "meinenummer", "%p"))
        provider.seed(FakeUserDictionaryProvider.Row("en_US", "omw", "on my way"))
        provider.seed(FakeUserDictionaryProvider.Row("en_US", "myphone", "%p"))

        // Inside the callback: load() copies the current built-ins into AUD right after it, on its
        // own thread, which would race a removal and read made from here.
        var removed: Int? = null
        var left: List<FakeUserDictionaryProvider.Row>? = null
        var removedAgain: Int? = null
        load(listOf(Locale.US)) {
            removed = pdu.removeRetiredDefaultsFromAud()
            left = provider.snapshot()
            removedAgain = pdu.removeRetiredDefaultsFromAud()
        }

        assertEquals(3, removed)
        assertEquals(
            setOf("omw" to "on my way", "myphone" to "%p"),
            left?.map { it.shortcut to it.word }?.toSet()
        )
        assertEquals(0, removedAgain)
    }

    @Test
    fun theShortcutsOfEveryKeyboardLanguageAreOn() {
        writeShortcuts()
        load(listOf(Locale.US, Locale.GERMAN))

        assertEquals(setOf("zzen", "zzde", "zzall"), shortcuts())
    }

    /** The manager gets the layout language plus its extras, and the extras' shortcuts come on. */
    @Test
    fun theDictionaryManagerSwitchesToEveryKeyboardLanguage() {
        writeShortcuts()
        load(listOf(Locale.US))
        assertEquals(setOf("zzen", "zzall"), shortcuts())
        // AUD is the master in the post-switch sync, so publish what is on disk first. Mark the
        // one-shot backfill done: run on observer registration it would race its own syncs.
        assertTrue(pdu.pushUserWordsToAud() > 0)
        context.getSharedPreferences("personal_dictionary_sync_state", Context.MODE_PRIVATE)
            .edit().putBoolean("user_words_pushed_to_aud_v1", true).commit()

        val keyboard = ResourceLocaleUtils.getKeyboardLocales(Locale.US, linkedSetOf(Locale.FRENCH))
        val manager = DictionaryManager.getInstance()
        manager.attachLoadedUtilForTest(pdu)
        try {
            manager.initialiseOrSwitchLanguages(context, keyboard)
            waitFor("the switch to $keyboard") { pdu.immutableLastActiveLocales.contains(Locale.FRENCH) }
        } finally {
            manager.detachForTest()
        }

        assertEquals(setOf("zzen", "zzfr", "zzall"), shortcuts())
    }

    /**
     * The stored list has the phone's language moved to the front; the same-languages check must
     * still match the list as passed, or every switch reloads and re-syncs AUD.
     */
    @Test
    fun switchingToTheSameLanguagesAgainIsANoOp_whenThePhonesLanguageIsAnExtra() {
        val phone = Locale.getDefault()
        Assume.assumeFalse(phone.language == "de")
        load(listOf(Locale.US))

        val keyboard = listOf(Locale.GERMAN, phone)
        assertEquals(true, switchTo(keyboard))
        assertEquals(false, switchTo(keyboard))
    }

    /**
     * Two of the keyboard's languages with the same shortcut: the earlier language's wins, as it
     * does for the built-in ones. Neither is the phone's language, which would be moved first.
     */
    @Test
    fun twoLanguagesWithTheSameShortcut_theEarlierLanguageWins() {
        Assume.assumeFalse(Locale.getDefault().language in setOf("de", "fr"))
        File(pduDir(), PersonalDictionaryConstants.WORD_SUBSTITUTION_FILE).writeText(
            """[{"key":"zzboth","type":"USER","version":16,"word":"de word","locale":"de","autoCapsEnabled":false},""" +
                """{"key":"zzboth","type":"USER","version":16,"word":"fr word","locale":"fr","autoCapsEnabled":false}]"""
        )
        load(listOf(Locale.GERMAN, Locale.FRENCH))
        assertEquals("de word", pdu.getWordSubstitutions()["zzboth"]?.word)

        // Read inside the callback: the AUD sync that follows a switch would otherwise race it.
        val done = CountDownLatch(1)
        var winner: String? = null
        pdu.switchInputLanguages(listOf(Locale.FRENCH, Locale.GERMAN), CompletionListener {
            winner = pdu.getWordSubstitutions()["zzboth"]?.word
            done.countDown()
        })
        assertTrue("switch never completed", done.await(15, TimeUnit.SECONDS))
        assertEquals("fr word", winner)
    }

    private fun switchTo(locales: List<Locale>): Boolean {
        val done = CountDownLatch(1)
        var switched: Boolean? = null
        pdu.switchInputLanguages(locales, CompletionListener { switched = it; done.countDown() })
        assertTrue("switch never completed", done.await(15, TimeUnit.SECONDS))
        return switched!!
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for: $what")
    }
}
