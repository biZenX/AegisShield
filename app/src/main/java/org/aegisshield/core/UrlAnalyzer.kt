package org.aegisshield.core

import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

enum class UrlRisk { INVALID, MIXED_SCRIPT, SUSPICIOUS_TLD, DEEP_SUBDOMAIN, REDIRECT_PARAMETER, USER_INFO }

data class UrlAnalysis(val host: String?, val risks: Set<UrlRisk>)

object UrlAnalyzer {
    private val suspiciousTlds = setOf("zip", "mov", "top", "xyz", "click", "work", "country", "gq", "tk")
    private val redirectKeys = setOf("url", "redirect", "redirect_uri", "redirect_url", "next", "return", "returnto", "continue", "dest", "destination")

    fun analyze(value: String): UrlAnalysis {
        val uri = try { URI(value.trim()) } catch (_: Exception) { return UrlAnalysis(null, setOf(UrlRisk.INVALID)) }
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return UrlAnalysis(null, setOf(UrlRisk.INVALID))
        val authority = uri.rawAuthority ?: return UrlAnalysis(null, setOf(UrlRisk.INVALID))
        val hostPart = authority.substringAfterLast('@').substringBefore(':')
        val host = DomainTrie.normalize(hostPart) ?: return UrlAnalysis(null, setOf(UrlRisk.INVALID))
        val risks = mutableSetOf<UrlRisk>()
        if ('@' in authority) risks += UrlRisk.USER_INFO
        val unicode = IDN.toUnicode(host)
        val mixedLabel = unicode.split('.').any { label ->
            val scripts = label.codePoints().toArray().asSequence().mapNotNull { cp ->
                if (!Character.isLetter(cp)) null else Character.UnicodeScript.of(cp)
            }.filterNot { it == Character.UnicodeScript.COMMON || it == Character.UnicodeScript.INHERITED }.toSet()
            scripts.size > 1
        }
        if (mixedLabel) risks += UrlRisk.MIXED_SCRIPT
        val labels = host.split('.')
        if (labels.last() in suspiciousTlds) risks += UrlRisk.SUSPICIOUS_TLD
        if (labels.size > 4) risks += UrlRisk.DEEP_SUBDOMAIN
        uri.rawQuery?.split('&')?.forEach { parameter ->
            val key = try { URLDecoder.decode(parameter.substringBefore('='), "UTF-8").lowercase(Locale.ROOT) } catch (_: IllegalArgumentException) { "" }
            if (key in redirectKeys) risks += UrlRisk.REDIRECT_PARAMETER
        }
        return UrlAnalysis(host, risks)
    }
}
