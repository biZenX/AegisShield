package org.aegisshield.core

import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException

/** Exact allow rules take priority over domain blocks and regular-expression blocks. */
class DomainFilter(starter: List<String>, blocked: List<String>, allowed: List<String>, expressions: List<String>) {
    private val starterTrie = DomainTrie(starter)
    private val blockTrie = DomainTrie(blocked)
    private val allowTrie = DomainTrie(allowed)
    private val patterns = expressions.also { require(it.size <= SafePattern.MAX_PATTERNS) }.map { SafePattern.compile(it) }

    fun blocks(domain: String): Boolean {
        val normalized = DomainTrie.normalize(domain) ?: return false
        if (allowTrie.contains(normalized)) return false
        return blockTrie.contains(normalized) || starterTrie.contains(normalized) || patterns.any { it.matcher(normalized).matches() }
    }
}

object SafePattern {
    const val MAX_PATTERN_LENGTH = 128
    const val MAX_PATTERNS = 32
    fun compile(expression: String): Pattern {
        require(expression.isNotBlank() && expression.length <= MAX_PATTERN_LENGTH) { "Invalid pattern length" }
        require('{' !in expression && '}' !in expression) { "Counted repetitions are not supported" }
        return try { Pattern.compile(expression) } catch (error: PatternSyntaxException) {
            throw IllegalArgumentException("Invalid regular expression", error)
        }
    }
}

object BandwidthEstimate {
    const val BYTES_PER_BLOCKED_REQUEST = 10240L
    fun fromBlockedCount(count: Long): Long {
        require(count >= 0)
        return if (count > Long.MAX_VALUE / BYTES_PER_BLOCKED_REQUEST) Long.MAX_VALUE else count * BYTES_PER_BLOCKED_REQUEST
    }
}
