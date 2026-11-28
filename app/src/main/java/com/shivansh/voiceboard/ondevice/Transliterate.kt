// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

/**
 * Devanagari → Roman, spelled the way people type Hinglish ("main kal aaunga", "karna", "nahi").
 * On-device Whisper writes Hindi in Devanagari; this turns it into Hinglish when the user wants Roman script.
 * Rule-based (with Hindi schwa deletion), so it is readable rather than perfect.
 */
object Transliterate {
    private val consonants = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'ळ' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        // precomposed nukta letters: क़ ख़ ग़ ज़ ड़ ढ़ फ़ य़
        'क़' to "q", 'ख़' to "kh", 'ग़' to "gh", 'ज़' to "z",
        'ड़' to "r", 'ढ़' to "rh", 'फ़' to "f", 'य़' to "y",
    )
    /** Consonant + nukta (U+093C) written as two code points. */
    private val nukta = mapOf('क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z", 'ड' to "r", 'ढ' to "rh", 'फ' to "f", 'य' to "y")
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e",
    )
    private val matras = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e",
    )
    private const val VIRAMA = '्'
    private const val NUKTA = '़'
    private const val ANUSVARA = 'ं'
    private const val CHANDRABINDU = 'ँ'
    private const val VISARGA = 'ः'
    private val others = mapOf('।' to ".", '॥' to ".", 'ॐ' to "om") + ('०'..'९').associateWith { (it - '०').toString() }

    fun hasDevanagari(text: String) = text.any { it in 'ऀ'..'ॿ' }

    fun toRoman(text: String): String {
        if (!hasDevanagari(text)) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (isWordChar(text[i])) {
                var j = i
                while (j < text.length && isWordChar(text[j])) j++
                out.append(word(text.substring(i, j)))
                i = j
            } else {
                out.append(others[text[i]] ?: text[i].toString())
                i++
            }
        }
        return out.toString()
    }

    private fun isWordChar(c: Char) = c in 'ऀ'..'ॿ' && c !in others.keys || c == '‌' || c == '‍'

    /** A syllable: consonant cluster part + its vowel ("" after virama, null = inherent a, maybe deleted). */
    private class Akshara(val consonant: String?, var vowel: String?, var nasal: Boolean = false, var visarga: Boolean = false) {
        val inherent get() = consonant != null && vowel == null
    }

    private fun word(w: String): String {
        val parts = mutableListOf<Akshara>()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            when {
                c == '‌' || c == '‍' -> Unit
                c in consonants -> {
                    val roman = if (i + 1 < w.length && w[i + 1] == NUKTA && c in nukta) nukta.getValue(c).also { i++ } else consonants.getValue(c)
                    parts += Akshara(roman, null)
                }
                c in vowels -> parts += Akshara(null, vowels.getValue(c))
                c in matras -> parts.lastOrNull()?.let { if (it.consonant != null) it.vowel = matras.getValue(c) }
                c == VIRAMA -> parts.lastOrNull()?.let { if (it.consonant != null) it.vowel = "" }
                c == ANUSVARA || c == CHANDRABINDU -> parts.lastOrNull()?.nasal = true
                c == VISARGA -> parts.lastOrNull()?.visarga = true
                c == NUKTA -> Unit
            }
            i++
        }
        if (parts.isEmpty()) return ""

        // schwa deletion: drop the inherent "a" at the end of the word (but not in one-letter words)…
        val deleted = BooleanArray(parts.size)
        if (parts.size > 1 && parts.last().inherent && !parts.last().nasal) deleted[parts.lastIndex] = true
        // …and in V C(a) C V, e.g. kar(a)naa → karnaa, mil(a)taa → miltaa, aap(a)kaa → aapkaa
        for (k in 1 until parts.size - 1) {
            if (!parts[k].inherent || parts[k].nasal || deleted[k - 1]) continue
            val prevHasVowel = parts[k - 1].vowel != "" // inherent or a real vowel, not a virama
            val next = parts[k + 1]
            val nextHasVowel = next.consonant != null && next.vowel != "" && !(k + 1 == parts.lastIndex && deleted[k + 1])
            if (prevHasVowel && nextHasVowel) deleted[k] = true
        }

        val sb = StringBuilder()
        parts.forEachIndexed { k, p ->
            p.consonant?.let { sb.append(it) }
            var v = when {
                p.vowel != null -> p.vowel!!
                deleted[k] -> ""
                else -> "a"
            }
            val last = k == parts.lastIndex
            var nasal = ""
            if (p.nasal) {
                val nextConsonant = parts.getOrNull(k + 1)?.consonant
                nasal = when {
                    nextConsonant != null && nextConsonant[0] in "pbm" -> "m"
                    last && v == "ee" -> { v = "i"; "" } // nahīṃ → nahi
                    last && v == "e" -> "in"             // meṃ → mein
                    else -> "n"                          // haiṃ → hain, hūm̐ → hoon
                }
            } else if (last) {
                v = when (v) { "aa" -> "a"; "ee" -> "i"; "oo" -> "u"; else -> v } // texting style: "karna", "pani"
            }
            sb.append(v).append(nasal)
            if (p.visarga) sb.append('h')
        }
        return sb.toString()
    }
}
