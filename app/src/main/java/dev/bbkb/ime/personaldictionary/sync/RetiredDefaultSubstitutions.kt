package dev.bbkb.ime.personaldictionary.sync

/**
 * Built-in text shortcuts that an earlier version copied into Android's user dictionary and that
 * no longer belong there: the phone number (`%p`) and PIN (`%P`) shortcuts, which were removed, and
 * the Android version (`%V`) shortcuts, now expanded by the keyboard and kept out of the system
 * dictionary like `%D`. Left there, each row came back as a user shortcut that typed its tag.
 * Generated from the shortcut files as they were before the change; only exact matches are removed.
 */
internal object RetiredDefaultSubstitutions {
    /** Shortcut to the phrase it used to expand to. */
    val PAIRS: Set<Pair<String, String>> = setOf(
        "amiñaver" to "%V",
        "benimnumaram" to "%p",
        "benimsürümüm" to "%V",
        "maversion" to "%V",
        "meinenummer" to "%p",
        "meinever" to "%V",
        "meranumber" to "%p",
        "meraver" to "%V",
        "meunúmero" to "%p",
        "mevaversió" to "%V",
        "mhver" to "%V",
        "miaversione" to "%V",
        "mijnnummer" to "%p",
        "mijnver" to "%V",
        "minhaver" to "%V",
        "minumero" to "%p",
        "minver" to "%V",
        "mionumero" to "%p",
        "mitnummer" to "%p",
        "mittnummer" to "%p",
        "miversion" to "%V",
        "mojaver" to "%V",
        "mojawer" to "%V",
        "mojbroj" to "%p",
        "mojeverze" to "%V",
        "moječíslo" to "%p",
        "monnumero" to "%p",
        "mr" to "%V",
        "mynumber" to "%p",
        "myver" to "%V",
        "mójnr" to "%p",
        "mš" to "%p",
        "nireber" to "%V",
        "nirezenbakia" to "%p",
        "nomerku" to "%p",
        "nomorsaya" to "%p",
        "nomsy" to "%p",
        "numărulmeu" to "%p",
        "omanro" to "%p",
        "omaver" to "%V",
        "omeunúmero" to "%p",
        "phbản" to "%V",
        "sajatszam" to "%p",
        "sajatver" to "%V",
        "verku" to "%V",
        "vermea" to "%V",
        "versy" to "%V",
        "ηέκδοσήμου" to "%V",
        "οαριθμόςμου" to "%p",
        "мверс" to "%V",
        "мойномер" to "%p",
        "המספרשלי" to "%p",
        "شمارهمن" to "%p",
        "نسخهمن" to "%V",
        "मेरापिन" to "पिन:%P",
        "मेरासंस" to "%V",
        "มล" to "%p",
        "เวอ" to "%V",
    )

    fun isRetired(key: String, word: String): Boolean = (key to word) in PAIRS
}
