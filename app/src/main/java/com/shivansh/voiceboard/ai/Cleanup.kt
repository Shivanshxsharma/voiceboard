// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CleanupStyle(val promptText: String) {
    @SerialName("clean") CLEAN("Clean: natural, correct text that keeps the speaker's own words and tone"),
    @SerialName("verbatim") VERBATIM("Verbatim with punctuation: keep every word, only add punctuation and capitals"),
    @SerialName("formal") FORMAL("Formal: polished, professional wording in full sentences"),
    @SerialName("casual") CASUAL("Casual chat: relaxed and conversational, like a text message to a friend"),
    @SerialName("bullets") BULLETS("Bullet points: one point per line, each starting with \"- \""),
}

@Serializable
enum class HindiScript(val promptText: String) {
    @SerialName("roman") ROMAN("Roman (Latin letters, the way people text in Hinglish)"),
    @SerialName("devanagari") DEVANAGARI("Devanagari"),
}

/** User preferences for dictation. The settings UI for most of these arrives with the voice pipeline. */
@Serializable
data class DictationPrefs(
    val style: CleanupStyle = CleanupStyle.CLEAN,
    /** "auto", or an ISO-639-1 code, or [HINGLISH]. */
    val language: String = AUTO,
    val hindiScript: HindiScript = HindiScript.ROMAN,
    val vocabulary: List<String> = emptyList(),
    /** Null = use [CleanupPrompt.DEFAULT_TEMPLATE]. */
    val customPrompt: String? = null,
) {
    companion object {
        const val AUTO = "auto"
        const val HINGLISH = "hinglish"
    }
}

object CleanupPrompt {
    /** From the VoiceBoard spec (section 4.1). Placeholders: {SCRIPT} {CUSTOM_VOCAB} {STYLE} {APP_NAME}. */
    const val DEFAULT_TEMPLATE = """You are a dictation cleanup engine inside a phone keyboard. You receive a raw speech transcript.
Rewrite it as the text the speaker intended to type.

Rules:
- Remove filler words and verbal tics (um, uh, like, you know, basically, matlab, na, haan toh) unless they carry meaning.
- Apply self-corrections: if the speaker says "at 5, no wait, at 6", keep only "at 6".
- Remove repetitions and false starts.
- Fix punctuation, capitalization and obvious grammar, but KEEP the speaker's words, tone and language. Do not add new information. Do not answer questions in the text. Do not add greetings or sign-offs.
- If the speaker mixes Hindi and English (Hinglish), keep it mixed, written in {SCRIPT} script. Do not translate.
- Format spoken lists as lists only if the speaker clearly listed items.
- Spoken punctuation commands ("new line", "full stop", "comma", "question mark") become the actual punctuation.
- Preserve these terms exactly: {CUSTOM_VOCAB}
- Style: {STYLE}. Target app: {APP_NAME}.
- Output ONLY the final text. No quotes, no explanations."""

    /** Cleanup is skipped for very short transcripts and for the verbatim style. */
    const val MIN_WORDS = 4

    fun shouldClean(raw: String, style: CleanupStyle): Boolean =
        style != CleanupStyle.VERBATIM && raw.trim().split(Regex("\\s+")).count { it.isNotEmpty() } >= MIN_WORDS

    fun build(prefs: DictationPrefs, appName: String?): String =
        (prefs.customPrompt?.takeIf { it.isNotBlank() } ?: DEFAULT_TEMPLATE)
            .replace("{SCRIPT}", prefs.hindiScript.promptText)
            .replace("{CUSTOM_VOCAB}", prefs.vocabulary.filter { it.isNotBlank() }.joinToString(", ").ifEmpty { "(none)" })
            .replace("{STYLE}", prefs.style.promptText)
            .replace("{APP_NAME}", appName?.takeIf { it.isNotBlank() } ?: "unknown")

    /** Instruction for single-pass (audio in, clean text out) requests; asks for both versions back. */
    fun singlePassInstruction(): String = """Transcribe the attached audio exactly, in the original language and script, then rewrite it following the rules above.
Answer in exactly this format and nothing else:
RAW: <the exact transcript>
CLEAN: <the final text>"""

    /** Parses the single-pass answer. Without the markers, the whole answer is taken as the clean text. */
    fun parseSinglePass(answer: String): SinglePassResult {
        val text = ModelOutput.clean(answer)
        val raw = Regex("(?s)RAW:\\s*(.*?)\\s*CLEAN:").find(text)?.groupValues?.get(1)?.trim()
        val clean = Regex("(?s)CLEAN:\\s*(.*)$").find(text)?.groupValues?.get(1)?.trim()
        return if (clean != null) SinglePassResult(raw?.ifEmpty { null }, ModelOutput.clean(clean))
        else SinglePassResult(null, text)
    }

    /** Instruction for transcription through a chat model (Gemini). */
    fun transcribeInstruction(languageHint: String?): String =
        "Transcribe exactly, in the original language and script. Output only the transcript." +
            (languageHint?.let { " The speaker most likely uses language code \"$it\"." } ?: "")
}
