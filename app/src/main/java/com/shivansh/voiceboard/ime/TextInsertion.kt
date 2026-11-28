// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

/** Fits dictated text to what is already before the cursor: a joining space and sentence capitals. */
object TextInsertion {
    private val noSpaceBefore = setOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '…', '%', '\'', '’')
    private val pronounI = Regex("^I(?:'|’|\\b)")

    /**
     * @param before text just before the cursor (a few dozen characters are enough), or null if unknown
     * @param vocabulary the user's terms; their capitalisation is never changed
     */
    fun prepare(text: String, before: CharSequence?, vocabulary: List<String> = emptyList()): String {
        var t = text.trim()
        if (t.isEmpty()) return t
        val prev = before?.toString().orEmpty()
        val sentenceStart = prev.isBlank() || prev.trimEnd().let { it.isEmpty() || it.last() in ".!?\n" } || prev.endsWith("\n")

        if (sentenceStart) {
            t = t.replaceFirstChar { if (it.isLowerCase()) it.titlecaseChar() else it }
        } else {
            val firstWord = t.takeWhile { it.isLetterOrDigit() || it == '\'' || it == '’' }
            val keep = firstWord.isEmpty() ||
                pronounI.containsMatchIn(t) ||
                firstWord.drop(1).any { it.isUpperCase() } || // NSUT, iPhone, McDonald
                firstWord.length == 1 && firstWord != "A" ||
                vocabulary.any { it.trim().startsWith(firstWord) }
            if (!keep && firstWord[0].isUpperCase()) t = t.replaceFirstChar { it.lowercaseChar() }
        }

        val needsSpace = prev.isNotEmpty() && !prev.last().isWhitespace() && t.first() !in noSpaceBefore &&
            prev.last() !in "([{\"“‘/@#"
        return if (needsSpace) " $t" else t
    }
}

/** Prompt for "voice editing": the user selects text, taps the mic and says what to do with it. */
object EditPrompt {
    const val SYSTEM = """You edit text inside a phone keyboard. You receive an instruction the user spoke and the text they selected.
Apply the instruction to the selected text and output ONLY the new text that should replace the selection.
Keep the original language unless the instruction asks for a translation. No quotes, no explanations."""

    fun user(instruction: String, selected: String) = "Instruction: ${instruction.trim()}\n\nSelected text:\n${selected}"
}
