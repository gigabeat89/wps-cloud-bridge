package th.gigabeat.wpscloudbridge

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale

enum class AppLanguage(val tag: String) {
    SYSTEM(""), ENGLISH("en"), THAI("th");

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

private val Context.languagePrefs get() = getSharedPreferences("app_language", Context.MODE_PRIVATE)

fun Context.appLanguage(): AppLanguage {
    val tag = if (Build.VERSION.SDK_INT >= 33) {
        getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language
    } else {
        languagePrefs.getString("tag", null)
    }
    return AppLanguage.fromTag(tag)
}

fun Activity.selectLanguage(language: AppLanguage) {
    if (language == appLanguage()) return
    if (Build.VERSION.SDK_INT >= 33) {
        getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
    } else {
        languagePrefs.edit { putString("tag", language.tag) }
        recreate()
    }
}

// Android 10–12 have no per-app locale service. Restrict the override to this context.
fun Context.localized(): Context {
    if (Build.VERSION.SDK_INT >= 33) return this
    val language = appLanguage()
    val locales = resources.configuration.locales
    val locale = if (language == AppLanguage.SYSTEM) {
        (0 until locales.size()).map { locales[it] }.firstOrNull { it.language == "en" || it.language == "th" }
            ?: Locale.ENGLISH
    } else Locale.forLanguageTag(language.tag)
    if (locales.size() == 1 && locales[0] == locale) return this
    return createConfigurationContext(Configuration().apply { setLocale(locale) })
}

fun Context.appString(@StringRes id: Int, vararg args: Any): String =
    localized().getString(id, *args)
