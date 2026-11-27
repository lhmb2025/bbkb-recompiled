package dev.bbkb.ime.core.suggestion

import com.blackberry.nuanceshim.WordInfo
import dev.bbkb.ime.core.engine.DictionaryLoader
import dev.bbkb.ime.core.engine.NuanceSDKDictionaryBridge
import dev.bbkb.ime.core.textinput.composing.ComposingSnapshot
import dev.bbkb.ime.core.textinput.composing.ComposingTextTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.ArrayList
import java.util.Locale

/**
 * Next-word predictions have no typed word: the top prediction must not be taken for one, or the
 * on-key view hides it and places the other words against its letters.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, instrumentedPackages = ["com.blackberry.nuanceshim"])
class SuggestionEnginePredictionTypedWordTest {

    private lateinit var loader: DictionaryLoader
    private lateinit var engine: SuggestionEngine

    @Before
    fun setUp() {
        loader = mock(DictionaryLoader::class.java)
        val bridge = mock(NuanceSDKDictionaryBridge::class.java)
        `when`(loader.isDictionaryReady()).thenReturn(true)
        `when`(loader.getMainDictionary()).thenReturn(bridge)
        `when`(bridge.shouldAutoCorrect(any(), any(), any())).thenReturn(false)
        engine = SuggestionEngine(loader)
    }

    private fun tracker(typed: String, predicting: Boolean): ComposingTextTracker {
        val t = mock(ComposingTextTracker::class.java)
        `when`(t.getComposingText()).thenReturn(typed)
        `when`(t.isComposing()).thenReturn(!predicting)
        `when`(t.isPredictionMode()).thenReturn(predicting)
        `when`(t.isStartOfSentence()).thenReturn(false)
        `when`(t.isAllCaps()).thenReturn(false)
        `when`(t.shouldCapitalizeFirstLetter()).thenReturn(false)
        `when`(t.hasDigits()).thenReturn(false)
        `when`(t.hasMultipleUpperCase()).thenReturn(false)
        `when`(t.isGestureInput()).thenReturn(false)
        `when`(t.looksLikeURL()).thenReturn(false)
        `when`(t.looksLikeEmail()).thenReturn(false)
        return t
    }

    private fun engineReturns(vararg words: Pair<String, Int>) {
        val result = SuggestionResult(Locale.US, 18, false)
        val list = ArrayList<SuggestedWords.SuggestedWordInfo>()
        for ((i, w) in words.withIndex()) {
            val info = WordInfo().apply { word = w.first }
            list.add(SuggestedWords.SuggestedWordInfo(w.first, 100 - i, w.second, null, -1, -1, info))
        }
        result.addSuggestions(list)
        `when`(loader.generateSuggestions(any(ComposingSnapshot::class.java), any(), any(), any(), anyInt())).thenReturn(result)
    }

    private fun run(typed: String, predicting: Boolean): SuggestedWords {
        var out: SuggestedWords? = null
        engine.getSuggestedWords(
            org.robolectric.RuntimeEnvironment.getApplication(),
            tracker(typed, predicting),
            PrevWordsInfo.EMPTY_PREV_WORDS_INFO,
            null,
            null,
            true,
            0,
        ) { out = it }
        return out!!
    }

    @Test
    fun predictions_haveNoTypedWord() {
        engineReturns("time" to 1, "is" to 1, "do" to 1)

        val words = run("", predicting = true)

        assertNull(words.mAutoCorrectWord)
        assertEquals("time", words.getWord(0))
    }

    @Test
    fun corrections_keepTheTypedWord() {
        engineReturns("wh" to 0, "what" to 1, "when" to 1)

        assertEquals("wh", run("wh", predicting = false).mAutoCorrectWord)
    }
}
