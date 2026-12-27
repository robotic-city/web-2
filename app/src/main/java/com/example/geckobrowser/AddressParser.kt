package com.example.geckobrowser

import java.net.URLEncoder

/** Převádí text z adresního řádku na URL: úplná adresa, doména bez https://, nebo hledaný výraz. */
object AddressParser {
    private val FULL_URL = Regex("^(https?://|about:).+", RegexOption.IGNORE_CASE)
    private val LOCAL_HOST = Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE)
    private val DOMAIN = Regex("^[\\p{L}\\p{N}_-]+(\\.[\\p{L}\\p{N}_-]+)*\\.\\p{L}[\\p{L}\\p{N}-]+\\.?(:\\d+)?([/?#].*)?$")

    fun toUrl(input: String, searchTemplate: String): String {
        val text = input.trim()
        val hasSpace = text.any { it.isWhitespace() }
        return when {
            !hasSpace && FULL_URL.matches(text) -> text
            // Zařízení v místní síti (router, NAS) většinou HTTPS nemají.
            !hasSpace && LOCAL_HOST.matches(text) -> "http://$text"
            !hasSpace && DOMAIN.matches(text) -> "https://$text"
            else -> searchTemplate.replace("%s", URLEncoder.encode(text, "UTF-8"))
        }
    }
}
