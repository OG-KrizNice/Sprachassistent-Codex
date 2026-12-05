package de.kriz.sprachassistent

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

internal data class UiLanguage(val tag: String, val title: String)

internal object AppLanguage {
    val choices = listOf(
        UiLanguage("de", "Deutsch"), UiLanguage("en", "English"), UiLanguage("zh-CN", "简体中文"),
        UiLanguage("hi", "हिन्दी"), UiLanguage("es", "Español"), UiLanguage("ar", "العربية"),
        UiLanguage("fr", "Français"), UiLanguage("bn", "বাংলা"), UiLanguage("pt", "Português"),
        UiLanguage("id", "Bahasa Indonesia"), UiLanguage("ru", "Русский")
    )
    @Volatile private var application: Context? = null
    @Volatile private var resourceContext: Context? = null

    fun initialize(context: Context) {
        application = context
        resourceContext = wrap(context)
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("ui_language", Context.MODE_PRIVATE)

    fun selected(context: Context): String =
        preferences(context).getString("locale", null)?.takeIf { tag -> choices.any { it.tag == tag } } ?: "de"

    val locale: Locale get() = Locale.forLanguageTag(application?.let(::selected) ?: "de")

    fun wrap(context: Context): Context {
        val locale = Locale.forLanguageTag(selected(context))
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }

    fun set(context: Context, tag: String): Boolean {
        if (tag == selected(context) || choices.none { it.tag == tag }) return false
        if (!preferences(context).edit().putString("locale", tag).commit()) return false
        application?.let { resourceContext = wrap(it) }
        return true
    }

    fun resources(): Resources = checkNotNull(resourceContext) { "App language has not been initialized." }.resources
}

internal fun tr(id: Int, vararg args: Any): String =
    if (args.isEmpty()) AppLanguage.resources().getString(id)
    else AppLanguage.resources().getString(id, *args)
