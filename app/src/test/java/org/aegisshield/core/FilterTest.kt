package org.aegisshield.core

import org.aegisshield.service.BootPolicy
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FilterTest {
    @Test fun `radix splitting and suffix boundaries`() {
        val trie = DomainTrie(listOf("example.com", "ample.com", "example.org", "a.example.net"))
        assertTrue(trie.contains("EXAMPLE.COM."))
        assertTrue(trie.contains("a.b.example.com"))
        assertTrue(trie.contains("ample.com"))
        assertTrue(trie.contains("example.org"))
        assertFalse(trie.contains("notexample.com"))
        assertFalse(trie.contains("example.com.evil"))
        assertFalse(trie.contains("example.net"))
    }

    @Test fun `fixed trie array allocation remains below budget`() {
        assertTrue(DomainTrie.ARRAY_BYTES < 15 * 1024 * 1024)
        val domains = (0 until 3000).map { "host$it.example.test" }
        val trie = DomainTrie(domains)
        assertTrue(trie.contains("x.host2999.example.test"))
        assertFalse(trie.contains("host3000.example.test"))
    }

    @Test fun `trie refuses entries beyond its fixed node capacity`() {
        val domains = (0 until DomainTrie.MAX_NODES + 1).map { "entry$it.example.test" }
        assertThrows(IllegalArgumentException::class.java) { DomainTrie(domains) }
    }

    @Test fun `allow domain overrides blocks and expression`() {
        val filter = DomainFilter(listOf("ads.example"), listOf("track.example"), listOf("safe.ads.example"), listOf(".*\\.evil\\.example"))
        assertTrue(filter.blocks("ads.example"))
        assertTrue(filter.blocks("a.track.example"))
        assertTrue(filter.blocks("x.evil.example"))
        assertFalse(filter.blocks("safe.ads.example"))
        assertFalse(filter.blocks("child.safe.ads.example"))
        assertFalse(filter.blocks("legitimate.example"))
    }

    @Test fun `regex rejects unsupported backreferences and large patterns`() {
        assertThrows(IllegalArgumentException::class.java) { SafePattern.compile("(a+)\\1") }
        assertThrows(IllegalArgumentException::class.java) { SafePattern.compile("a".repeat(129)) }
        assertThrows(IllegalArgumentException::class.java) { SafePattern.compile("(a{1000}){1000}") }
        assertThrows(IllegalArgumentException::class.java) { DomainFilter(emptyList(), emptyList(), emptyList(), List(33) { "a" }) }
        val pattern = SafePattern.compile("(a+)+b")
        assertFalse(pattern.matcher("a".repeat(253)).matches())
    }

    @Test fun `estimate is deterministic and saturates`() {
        assertEquals(0L, BandwidthEstimate.fromBlockedCount(0))
        assertEquals(30720L, BandwidthEstimate.fromBlockedCount(3))
        assertEquals(Long.MAX_VALUE, BandwidthEstimate.fromBlockedCount(Long.MAX_VALUE))
        assertThrows(IllegalArgumentException::class.java) { BandwidthEstimate.fromBlockedCount(-1) }
    }

    @Test fun `boot policy requires boot action enabled state and permission`() {
        val boot = "android.intent.action.BOOT_COMPLETED"
        assertTrue(BootPolicy.shouldRestart(boot, true, true))
        assertFalse(BootPolicy.shouldRestart(boot, false, true))
        assertFalse(BootPolicy.shouldRestart(boot, true, false))
        assertFalse(BootPolicy.shouldRestart("other", true, true))
    }
}
