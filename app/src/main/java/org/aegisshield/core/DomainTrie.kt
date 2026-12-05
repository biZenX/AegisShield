package org.aegisshield.core

import java.net.IDN
import java.util.Locale

/** A compressed radix trie over reversed ASCII domains, stored in fixed-size primitive arrays. */
class DomainTrie(domains: Iterable<String>) {
    private val starts = IntArray(MAX_NODES)
    private val lengths = IntArray(MAX_NODES)
    private val children = IntArray(MAX_NODES)
    private val siblings = IntArray(MAX_NODES)
    private val terminal = ByteArray(MAX_NODES)
    private val labels = ByteArray(MAX_LABEL_BYTES)
    private var nodeCount = 1
    private var labelCount = 0

    init {
        domains.forEach { domain -> normalize(domain)?.let { insert(it.reversed() + ".") } }
    }

    private fun newNode(): Int {
        require(nodeCount < MAX_NODES) { "Domain filter node limit exceeded" }
        return nodeCount++
    }

    private fun insert(key: String) {
        var parent = 0
        var position = 0
        while (position < key.length) {
            var node = children[parent]
            while (node != 0 && labels[starts[node]].toInt() != key[position].code) node = siblings[node]
            if (node == 0) {
                val remaining = key.length - position
                require(labelCount + remaining <= labels.size) { "Domain filter label limit exceeded" }
                val created = newNode()
                starts[created] = labelCount
                lengths[created] = remaining
                for (i in position until key.length) labels[labelCount++] = key[i].code.toByte()
                terminal[created] = 1
                siblings[created] = children[parent]
                children[parent] = created
                return
            }
            var common = 0
            while (common < lengths[node] && position + common < key.length &&
                labels[starts[node] + common].toInt() == key[position + common].code) common++
            if (common < lengths[node]) {
                val suffix = newNode()
                starts[suffix] = starts[node] + common
                lengths[suffix] = lengths[node] - common
                children[suffix] = children[node]
                terminal[suffix] = terminal[node]
                lengths[node] = common
                children[node] = suffix
                terminal[node] = 0
            }
            position += common
            if (position == key.length) {
                terminal[node] = 1
                return
            }
            parent = node
        }
    }

    fun contains(domain: String): Boolean {
        val key = (normalize(domain) ?: return false).reversed() + "."
        var parent = 0
        var position = 0
        while (position < key.length) {
            var node = children[parent]
            while (node != 0 && labels[starts[node]].toInt() != key[position].code) node = siblings[node]
            if (node == 0 || position + lengths[node] > key.length) return false
            for (index in 0 until lengths[node]) {
                if (labels[starts[node] + index].toInt() != key[position + index].code) return false
            }
            position += lengths[node]
            if (terminal[node].toInt() != 0) return true
            parent = node
        }
        return false
    }

    companion object {
        const val MAX_NODES = 32768
        const val MAX_LABEL_BYTES = 1048576
        const val ARRAY_BYTES = MAX_NODES * (4 * Int.SIZE_BYTES + 1) + MAX_LABEL_BYTES
        fun normalize(domain: String): String? = try {
            val value = IDN.toASCII(domain.trim().trimEnd('.'), IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
            value.takeIf { it.isNotEmpty() && it.length <= 253 && it.split('.').all { part -> part.isNotEmpty() && part.length <= 63 } }
        } catch (_: IllegalArgumentException) { null }
    }
}
