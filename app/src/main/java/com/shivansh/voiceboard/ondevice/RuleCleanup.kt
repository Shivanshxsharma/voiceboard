// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

/**
 * On-device cleanup without a language model: removes filler words, applies simple self-corrections
 * ("at 5, no wait, 6"), drops stuttered repeats, turns spoken punctuation into punctuation and fixes
 * spacing and sentence capitals. Conservative on purpose: when unsure, it keeps the words.
 */
object RuleCleanup {
    /** Sounds that are never words. */
    private val hesitations = Regex(
        "(?i)(?<![\\p{L}'])(?:u+m+|u+h+m*|e+r+m+|e+r|a+h+|h+m+|m+h*m+|mhm|matlab|haan\\s+toh)(?![\\p{L}'])\\s*,?"
    )

    /** "so like, …" / "so um …" opening a sentence. */
    private val openingSo = Regex("(?i)(^|[.!?]\\s+)so\\s+like\\b\\s*,?\\s*")

    /** Phrase fillers only when set off by commas (", you know,") or opening a sentence ("Basically, …"). */
    private val phraseFillers = listOf("like", "you know", "i mean", "basically", "kind of", "sort of")
    private val commaFillers = Regex("(?i),\\s*(?:" + phraseFillers.joinToString("|") { it.replace(" ", "\\s+") } + ")\\s*,")
    private val openingFillers = Regex("(?i)(^|[.!?]\\s+)(?:" + phraseFillers.joinToString("|") { it.replace(" ", "\\s+") } + ")\\s*,\\s*")

    /** Markers after which the speaker corrects what they just said. */
    private val corrections = Regex("(?i),?\\s*\\b(?:no,?\\s+wait|sorry,?\\s+i\\s+mean|actually,?\\s+no|scratch\\s+that)\\b,?\\s*")

    private val spokenPunctuation = listOf(
        Regex("(?i)\\s*\\bnew\\s+paragraph\\b[.,]?\\s*") to "\n\n",
        Regex("(?i)\\s*\\b(?:new|next)\\s+line\\b[.,]?\\s*") to "\n",
        Regex("(?i)\\s*\\bfull\\s+stop\\b[.,]?") to ".",
        Regex("(?i)\\s*\\bquestion\\s+mark\\b[.,]?") to "?",
        Regex("(?i)\\s*\\bexclamation\\s+(?:mark|point)\\b[.,]?") to "!",
        Regex("(?i)\\s*,?\\s*\\bcomma\\b[.,]?") to ",",
    )

    fun clean(raw: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return t
        t = applyCorrections(t)
        t = hesitations.replace(t, " ").trim()
        t = openingSo.replace(t) { it.groupValues[1] }
        t = commaFillers.replace(t, " ")
        t = openingFillers.replace(t) { it.groupValues[1] }
        for ((regex, replacement) in spokenPunctuation) t = regex.replace(t, replacement)
        t = dropRepeats(t)
        t = tidy(t)
        if (t.isNotEmpty() && t.last().isLetterOrDigit() && t.split(' ').size >= 3) t += "."
        return t
    }

    /**
     * "at 5, no wait, 6 pm" → "at 6 pm"; "meet Rahul no wait Rohan" → "meet Rohan".
     * The word before the marker is replaced; if the correction is a number, the nearest number before it.
     */
    private fun applyCorrections(text: String): String {
        var t = text
        repeat(5) {
            val m = corrections.find(t) ?: return t
            val before = t.substring(0, m.range.first).trimEnd()
            val after = t.substring(m.range.last + 1).trimStart()
            val nextWord = after.takeWhile { !it.isWhitespace() }.trimEnd(',', '.')
            if (before.isEmpty() || nextWord.isEmpty()) {
                t = "$before $after".trim()
                return@repeat
            }
            val words = before.split(Regex("\\s+")).toMutableList()
            val idx = if (nextWord.any { it.isDigit() })
                words.indexOfLast { w -> w.any { it.isDigit() } }.takeIf { it >= 0 } ?: words.lastIndex
            else words.lastIndex
            words.removeAt(idx)
            t = (words.joinToString(" ") + " " + after).trim()
        }
        return t
    }

    /** "I I think the the plan" → "I think the plan" (only exact, adjacent repeats). */
    private fun dropRepeats(text: String): String =
        Regex("(?i)\\b(\\p{L}+)(?:\\s+\\1\\b)+").replace(text) { it.groupValues[1] }

    private fun tidy(text: String): String {
        var t = text
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\s+([,.!?;:])"), "$1")
            .replace(Regex("([,!?;:])(?=[\\p{L}])"), "$1 ")
            .replace(Regex(",{2,}"), ",")
            .replace(Regex(",\\s*([.!?])"), "$1")
            .replace(Regex("^[,.;:\\s]+"), "")
            .trim()
        // capital at the start of each sentence and line, and the pronoun I
        t = Regex("(^|[.!?]\\s+|\\n)(\\p{Ll})").replace(t) { it.groupValues[1] + it.groupValues[2].uppercase() }
        t = Regex("(?<![\\p{L}'’])i(?=(?:['’](?:m|ll|ve|d))?(?![\\p{L}'’]))").replace(t, "I")
        return t
    }
}
