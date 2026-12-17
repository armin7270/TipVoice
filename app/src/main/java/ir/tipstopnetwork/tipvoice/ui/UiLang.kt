package ir.tipstopnetwork.tipvoice.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UI language: Persian by default, English optional. MainActivity collects [language]
 * and re-keys the whole tree, so plain [t] calls anywhere in the UI stay correct.
 */
object UiLang {
    private val _language = MutableStateFlow("fa")
    val language: StateFlow<String> = _language.asStateFlow()

    val isPersian: Boolean get() = _language.value != "en"

    fun set(code: String) {
        _language.value = if (code == "en") "en" else "fa"
    }
}

/** Bilingual UI string: Persian first (default), English second. */
fun t(fa: String, en: String): String = if (UiLang.isPersian) fa else en
