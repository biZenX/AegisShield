package org.aegisshield.core

import java.util.Locale

data class ScamAssessment(val score: Int, val urls: List<String>, val reasons: Set<String>) {
    val highRisk: Boolean get() = score >= 5
}

object ScamScorer {
    private val urls = Regex("https?://[^\\s<>\\\"\\u060C]+", RegexOption.IGNORE_CASE)
    private val otp = listOf("verification code", "one-time password", "one time password", "otp", "رمز التحقق", "رمز التأكيد", "كود التحقق", "كلمة المرور لمرة واحدة")
    private val solicitation = listOf("send", "share", "tell us", "provide", "enter", "أرسل", "ارسل", "شارك", "أدخل", "ادخل", "اعطنا")
    private val urgency = listOf("account suspended", "account will be suspended", "account locked", "verify immediately", "urgent", "حسابك موقوف", "سيتم إيقاف حسابك", "سيتم تعليق حسابك", "تحقق فوراً", "عاجل")

    fun assess(text: String): ScamAssessment {
        val normalized = text.lowercase(Locale.ROOT)
        val links = urls.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '!', '?', '،') }.distinct().take(20).toList()
        val reasons = mutableSetOf<String>()
        var score = 0
        if (otp.any(normalized::contains) && solicitation.any(normalized::contains)) {
            score += 5
            reasons += "otp"
        }
        if (urgency.any(normalized::contains)) {
            score += 3
            reasons += "urgency"
        }
        for (link in links) {
            val risks = UrlAnalyzer.analyze(link).risks
            if (UrlRisk.MIXED_SCRIPT in risks || UrlRisk.USER_INFO in risks) {
                score += 5
                reasons += "deceptive_host"
            }
            if (UrlRisk.SUSPICIOUS_TLD in risks || UrlRisk.DEEP_SUBDOMAIN in risks || UrlRisk.REDIRECT_PARAMETER in risks) {
                score += 2
                reasons += "suspicious_url"
            }
        }
        return ScamAssessment(score.coerceAtMost(100), links, reasons)
    }
}
