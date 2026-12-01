package eu.woshicado.circletoshare

import android.content.Context
import android.icu.text.ListFormatter
import java.util.Locale

/**
 * Someone who translated the app, as the licenses page thanks them: [name]
 * as they go by, [github] their account there (the row then opens its
 * page), and the [languages] they translated it into, as the tags of their
 * values-xx folders ("en" for values/).
 */
internal class Translator(
    val name: String,
    val github: String? = null,
    val languages: List<String>,
)

/**
 * Who translated the app, in the order shown. A new translation: add its
 * language to the [Translator.languages] of who made it, or a line for
 * them.
 */
internal val translators = listOf(
    Translator("Joshua Meyer", github = "woshicado", languages = listOf("en", "de")),
    Translator("Sup-25498", github = "Sup-25498", languages = listOf("ar")),
)

/** Their page, if they have one. */
internal val Translator.url: String?
    get() = github?.let { "https://github.com/$it" }

/** Their languages, named in the language [context] is in: "English and
 *  German". */
internal fun Translator.languageNames(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return ListFormatter.getInstance(locale).format(languages.map { tag ->
        Locale.forLanguageTag(tag).getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    })
}
