package pro.ox1ab.notefall.ui

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

private const val PREF_LANGUAGE = "language"

/** The language of the app's text; [tag] is empty to follow the system. */
enum class Language(val tag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    TRADITIONAL("zh-Hant"),
    SIMPLIFIED("zh-Hans"),
    ;

    companion object {
        /**
         * The one a language tag stands for, as stored here or set in the system's settings;
         * [SYSTEM] for none or an unknown one.
         */
        fun of(tag: String?): Language {
            val locale = Locale.forLanguageTag(tag.orEmpty())
            return when {
                locale.language == "en" -> ENGLISH
                locale.language != "zh" -> SYSTEM
                locale.script == "Hant" -> TRADITIONAL
                locale.script == "Hans" -> SIMPLIFIED
                locale.country in setOf("TW", "HK", "MO") -> TRADITIONAL
                else -> SIMPLIFIED
            }
        }
    }
}

/**
 * The per-app language. From Android 13 the system keeps and applies it; before that it is kept
 * here and put on every context whose text is shown.
 */
object AppLanguage {
    fun current(context: Context): Language =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            Language.of(if (locales.isEmpty) null else locales[0].toLanguageTag())
        } else {
            Language.of(prefs(context).getString(PREF_LANGUAGE, null))
        }

    /** [context], speaking the chosen language: for an activity's base and for text outside one. */
    fun localized(context: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return context
        val language = current(context)
        if (language == Language.SYSTEM) return context
        val config = Configuration()
        config.setLocales(LocaleList(Locale.forLanguageTag(language.tag)))
        return context.createConfigurationContext(config)
    }

    /** Stores [language] and re-creates [activity] in it. */
    fun choose(activity: Activity, language: Language) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The system re-creates the activity itself.
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(language.tag)
        } else if (language != current(activity)) {
            prefs(activity).edit().putString(PREF_LANGUAGE, language.tag).apply()
            activity.recreate()
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("language", Context.MODE_PRIVATE)
}
