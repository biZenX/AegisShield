package org.aegisshield.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CoreTest {
    @Test fun `trie matches boundaries and normalized names`() {
        val trie = DomainTrie(listOf("Example.COM.", "bad.test"))
        assertTrue(trie.contains("a.example.com"))
        assertTrue(trie.contains("EXAMPLE.com."))
        assertFalse(trie.contains("notexample.com"))
        assertFalse(trie.contains("example.com.evil.test"))
        assertFalse(trie.contains(""))
    }

    @Test fun `unicode domain and punycode match`() {
        val trie = DomainTrie(listOf("bücher.example"))
        assertTrue(trie.contains("xn--bcher-kva.example"))
    }

    @Test fun `mixed script and redirect are reported`() {
        val analysis = UrlAnalyzer.analyze("https://pаypal.example/path?redirect=https%3A%2F%2Fevil.test")
        assertTrue(UrlRisk.MIXED_SCRIPT in analysis.risks)
        assertTrue(UrlRisk.REDIRECT_PARAMETER in analysis.risks)
        assertTrue(UrlRisk.INVALID in UrlAnalyzer.analyze("javascript:alert(1)").risks)
    }

    @Test fun `scorer recognizes english and arabic solicitation`() {
        assertTrue(ScamScorer.assess("Send your verification code now").highRisk)
        assertTrue(ScamScorer.assess("أرسل رمز التحقق الآن").highRisk)
        assertFalse(ScamScorer.assess("Your verification code is 123456").highRisk)
    }

    @Test fun `flags dangerous user info and limits benign text`() {
        assertTrue(UrlRisk.USER_INFO in UrlAnalyzer.analyze("https://bank.example@evil.test/").risks)
        assertTrue(ScamScorer.assess("Hello there").urls.isEmpty())
    }
}
