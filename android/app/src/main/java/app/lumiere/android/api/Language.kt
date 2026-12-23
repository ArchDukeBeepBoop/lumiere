package app.lumiere.android.api

import java.util.Locale

/** What a file says of a track it gives no language: unknown, several, or no words at all. */
private val UNNAMED = setOf("", "und", "mul", "zxx", "mis")

/** Codes some files still carry beside the ones Java knows. */
private val OLDER = mapOf(
    "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl", "fre" to "fr",
    "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi", "may" to "ms", "per" to "fa",
    "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy", "scc" to "sr", "scr" to "hr", "iw" to "he", "in" to "id", "ji" to "yi",
)

/** "jpn" to "ja", for every language that has two letters. */
private val TWO_LETTERS: Map<String, String> by lazy {
    Locale.getISOLanguages().filter { it.length == 2 }
        .associateBy { runCatching { Locale.forLanguageTag(it).isO3Language }.getOrDefault("") } + OLDER
}

/**
 * A language by its two letters, where it has them. A file says "jpn", a subtitle beside it "ja", and the player "ja" or, for
 * a few, something longer ("no-nob", "ms-ind"), so whatever is compared goes through here first. Null where none is named.
 */
fun languageCode(tag: String?): String? {
    val parts = tag?.trim()?.lowercase(Locale.ROOT)?.split('-', '_') ?: return null
    // Three letters after the first name the language itself. Two are a country, four a script.
    val own = parts.drop(1).firstNotNullOfOrNull { part -> TWO_LETTERS[part].takeIf { part.length == 3 } }
    val code = own ?: TWO_LETTERS[parts[0]] ?: parts[0]
    return (OLDER[code] ?: code).takeUnless { it in UNNAMED }
}

/** "ja" or "jpn" as "Japanese", in the device's language. The code itself where it names no language. */
fun languageName(code: String): String = Locale.forLanguageTag(languageCode(code) ?: code).getDisplayLanguage(Locale.getDefault())
    .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }?.replaceFirstChar { it.uppercase() } ?: code.uppercase()
