package dev.bbkb.ime.personaldictionary.macro

import android.content.Context
import androidx.annotation.VisibleForTesting
import dev.bbkb.ime.personaldictionary.util.LogUtil
import dev.bbkb.ime.personaldictionary.model.WordSubstitution
import java.util.Locale

/** Expands built-in macro tags (`%D`, `%T`, ...) and custom macros in a substitution's word. */
object DynamicContentHandler {
    private const val TAG = "DynamicContentHandler"

    fun handleDynamicContent(context: Context, ws: WordSubstitution, locale: Locale): String {
        var word = ws.word
        if (word.contains("%")) {
            val customMacros = CustomMacroRepository(context).getAllMacros()
            // A custom macro made before its tag became a built-in (%V) keeps its meaning.
            val customTags = customMacros.mapTo(HashSet()) { it.fullTag }
            // entries, not values(): values() clones the array on every expansion.
            for (type in DynamicMacroType.entries) {
                if (!word.contains("%")) break
                if (type.tag in customTags) continue
                word = evaluateMacro(context, ws, type, word, locale)
            }
            word = expandCustomMacros(word, customMacros)
        }
        return word
    }

    private fun expandCustomMacros(text: String, customMacros: List<CustomMacro>): String {
        if (!text.contains("%")) return text

        var result = text
        for (macro in customMacros) {
            result = result.replace(macro.fullTag, macro.value)
        }
        return result
    }

    @VisibleForTesting
    fun evaluateMacro(
        context: Context,
        ws: WordSubstitution,
        type: DynamicMacroType,
        text: String,
        locale: Locale
    ): String {
        val tag = type.tag
        if (!text.contains(tag)) {
            return text
        }
        val dynamicText = type.handler.getDynamicText(context, locale)
        if (!dynamicText.isNullOrEmpty()) {
            return text.replace(tag, dynamicText)
        }
        if (!type.canExpectNullOrEmpty) {
            LogUtil.e(TAG, "Expected that the macro would be expanded but null/empty was returned so replacing tag with WS key, locale: $locale, macroType: $type")
        }
        return text.replace(tag, ws.key)
    }
}
