package org.aegisshield.core

import java.net.IDN
import java.util.Locale

/** A reversed-label trie. A rule also matches all subdomains of that rule. */
class DomainTrie(domains: Iterable<String>) {
    private class Node {
        val children = HashMap<String, Node>()
        var terminal = false
    }

    private val root = Node()

    init {
        for (domain in domains) {
            val normalized = normalize(domain) ?: continue
            var node = root
            for (label in normalized.split('.').asReversed()) {
                node = node.children.getOrPut(label) { Node() }
            }
            node.terminal = true
        }
    }

    fun contains(domain: String): Boolean {
        val normalized = normalize(domain) ?: return false
        var node = root
        for (label in normalized.split('.').asReversed()) {
            node = node.children[label] ?: return false
            if (node.terminal) return true
        }
        return false
    }

    companion object {
        fun normalize(domain: String): String? = try {
            val value = IDN.toASCII(domain.trim().trimEnd('.'), IDN.USE_STD3_ASCII_RULES)
                .lowercase(Locale.ROOT)
            value.takeIf { it.isNotEmpty() && it.length <= 253 && it.split('.').all { part -> part.isNotEmpty() && part.length <= 63 } }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
