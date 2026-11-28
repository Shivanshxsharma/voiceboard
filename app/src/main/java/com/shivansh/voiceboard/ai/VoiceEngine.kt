// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import android.content.Context
import com.shivansh.voiceboard.ime.EditPrompt
import com.shivansh.voiceboard.ondevice.OnDeviceModel
import com.shivansh.voiceboard.ondevice.OnDeviceModels
import com.shivansh.voiceboard.ondevice.OnDeviceStt
import com.shivansh.voiceboard.ondevice.RuleCleanup
import com.shivansh.voiceboard.ondevice.Transliterate
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import kotlinx.coroutines.flow.first

/** Language hint and Whisper prompt derived from the user's language settings. */
data class SttHints(val languageHint: String?, val prompt: String?, val scriptNote: String?) {
    companion object {
        /** A Roman-script Hinglish sample nudges Whisper to write Hindi in Latin letters instead of translating. */
        const val HINGLISH_PROMPT = "Haan yaar, kal meeting hai na, toh I'll be a bit late. Main 5 baje tak pahunch jaunga, okay?"

        fun from(prefs: DictationPrefs): SttHints = when (prefs.language) {
            DictationPrefs.AUTO -> SttHints(null, null, null)
            DictationPrefs.HINGLISH -> when (prefs.hindiScript) {
                HindiScript.ROMAN -> SttHints(null, HINGLISH_PROMPT,
                    "The speaker mixes Hindi and English. Write Hindi words in Roman (Latin) letters, as in Hinglish texting. Do not translate.")
                HindiScript.DEVANAGARI -> SttHints("hi", null,
                    "The speaker mixes Hindi and English. Write Hindi words in Devanagari and English words in Latin letters. Do not translate.")
            }
            "hi" -> SttHints("hi", null, if (prefs.hindiScript == HindiScript.ROMAN) "Write Hindi in Roman (Latin) letters." else null)
            else -> SttHints(prefs.language, null, null)
        }

        /**
         * On-device Whisper gets no prompt, so for Hindi and Hinglish it is told the language ("hi") and
         * writes Devanagari, which [Transliterate] turns into Roman script if wanted. Auto-detect is
         * left to Whisper.
         */
        fun onDeviceLanguage(prefs: DictationPrefs): String? = when (prefs.language) {
            DictationPrefs.AUTO -> null
            DictationPrefs.HINGLISH -> "hi"
            else -> prefs.language
        }
    }
}

/** What dictation produced, who produced it, and how long each step took. */
data class DictationResult(
    val raw: String,
    val text: String,
    val sttProviderId: String,
    /** Null when cleanup was skipped (short text, verbatim style, cleanup off) or done in the same request. */
    val cleanupProviderId: String?,
    val singlePass: Boolean,
    /** Providers that failed before the ones above succeeded, for the "used X instead" toast. */
    val fallbacks: List<FailedAttempt>,
    val sttMs: Long = 0,
    val cleanupMs: Long = 0,
)

enum class DictationStage { TRANSCRIBING, CLEANING, EDITING }

/**
 * Picks providers from the user's settings and runs speech-to-text and cleanup with fallback.
 * Only does network calls when [transcribe], [cleanup], [dictate] or [edit] are called (by user action).
 */
class VoiceEngine(private val context: Context) {
    private val settings = VoiceBoardSettings.get(context)
    private val secrets = SecretStore.get(context)

    /** The clients to try, in order, built from current settings. Keys are read here, right before use. */
    data class Plan(
        val stt: List<SttProvider>,
        val cleanup: List<LlmTarget>,
        val singlePass: SinglePassProvider?,
        val cleanupOff: Boolean,
        /** Speech-to-text runs on the phone (no audio leaves it). */
        val onDevice: Boolean = false,
        /** Cleanup by on-phone rules instead of an LLM. */
        val rules: Boolean = false,
    )

    /** The on-device model to use: the chosen one if installed, else the first installed one. */
    fun onDeviceModel(prefs: DictationPrefs): OnDeviceModel? =
        OnDeviceModels.get(prefs.onDeviceModel)?.takeIf { OnDeviceModels.isInstalled(context, it) }
            ?: OnDeviceModels.installed(context).firstOrNull()

    /**
     * @param privateField password or incognito field: only on-device speech-to-text and rule cleanup,
     *   never the network, whatever the routing says
     */
    suspend fun plan(prefs: DictationPrefs, privateField: Boolean = false): Plan {
        val routing = settings.routing.first()
        val onDeviceOnly = privateField || !BuildConfig.NETWORK_ENABLED
        if (onDeviceOnly || routing.sttProvider == VoiceRouting.ON_DEVICE) {
            val model = onDeviceModel(prefs)
            val stt = OnDeviceStt.get(context).also { it.use(model) }
            val sttList = if (model != null) listOf<SttProvider>(stt) else emptyList()
            if (onDeviceOnly || routing.cleanupProvider == VoiceRouting.RULES)
                return Plan(sttList, emptyList(), null, cleanupOff = false, onDevice = true, rules = true)
            // on-device speech, cloud cleanup (the user chose that combination)
            val cloud = cloudPlan(routing)
            return cloud.copy(stt = sttList, singlePass = null, onDevice = true)
        }
        return cloudPlan(routing)
    }

    private suspend fun cloudPlan(routing: VoiceRouting): Plan {
        val factory = ProviderNetwork.factory ?: return Plan(emptyList(), emptyList(), null, true)
        if (secrets.isLocked()) return Plan(emptyList(), emptyList(), null, true)
        val presets = ProviderPresets.all(context)
        val configs = settings.providerConfigs.first()
        val keys = mutableMapOf<String, String?>()
        suspend fun key(id: String) = keys.getOrPut(id) { secrets.get(id) }

        suspend fun eligibleIds(forStt: Boolean) = presets.filter { p ->
            val c = configs[p.id] ?: return@filter false
            (if (forStt) p.supportsStt else p.supportsLlm) && c.enabled &&
                (if (forStt) c.sttModel(p) else c.llmModel(p)) != null && key(p.id) != null
        }.map { it.id }

        val sttIds = FallbackChain.order(routing.sttProvider, routing.sttOrder, eligibleIds(true), routing.fallback)
        val stt = sttIds.mapNotNull { id ->
            val p = presets.first { it.id == id }
            factory.stt(p, configs[id] ?: ProviderConfig(), key(id) ?: return@mapNotNull null)
        }
        val cleanupOff = routing.cleanupProvider == VoiceRouting.NO_CLEANUP
        val rules = routing.cleanupProvider == VoiceRouting.RULES
        val llmIds = FallbackChain.order(routing.cleanupProvider, routing.cleanupOrder, eligibleIds(false), routing.fallback)
        val cleanup = llmIds.mapNotNull { id ->
            val p = presets.first { it.id == id }
            val c = configs[id] ?: ProviderConfig()
            val llm = factory.llm(p, c, key(id) ?: return@mapNotNull null) ?: return@mapNotNull null
            LlmTarget(llm, cleanupModel(p, c, routing.cleanupQuality) ?: return@mapNotNull null)
        }
        val primaryStt = presets.firstOrNull { it.id == sttIds.firstOrNull() }
        val singlePass = if (routing.singlePass && !cleanupOff && !rules && primaryStt?.stt?.singlePass == true)
            key(primaryStt.id)?.let { factory.singlePass(primaryStt, configs[primaryStt.id] ?: ProviderConfig(), it) }
        else null
        // the cleanup list is kept even with cleanup off: voice editing needs an LLM
        return Plan(stt, cleanup, singlePass, cleanupOff, rules = rules)
    }

    /** The curated model for the chosen quality, or the provider's own model setting for CUSTOM. */
    private fun cleanupModel(preset: ProviderPreset, config: ProviderConfig, quality: CleanupQuality): String? =
        quality.tier?.let { preset.llm?.modelFor(it)?.id } ?: config.llmModel(preset)

    suspend fun transcribe(plan: Plan, audio: ByteArray, mimeType: String, prefs: DictationPrefs): Result<ChainResult<String>> {
        val hints = SttHints.from(prefs)
        return FallbackChain.run(plan.stt, { it.id }) {
            val language = if (it is OnDeviceStt) SttHints.onDeviceLanguage(prefs) else hints.languageHint
            it.transcribe(audio, mimeType, language, if (it.takesInstructions) hints.scriptNote else hints.prompt, prefs.vocabulary)
                .mapCatching { text ->
                    text.trim().ifEmpty { throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty transcript") }
                }
        }
    }

    /** Null result = cleanup was not needed or is off. */
    suspend fun cleanup(plan: Plan, raw: String, prefs: DictationPrefs, appName: String?): Result<ChainResult<String>>? {
        if (plan.cleanupOff || prefs.style == CleanupStyle.VERBATIM) return null
        if (plan.rules) return Result.success(ChainResult(RuleCleanup.clean(raw), VoiceRouting.RULES, emptyList()))
        if (!CleanupPrompt.shouldClean(raw, prefs.style)) return null
        val system = CleanupPrompt.build(prefs, appName)
        return FallbackChain.run(plan.cleanup, { it.id }) { target ->
            target.provider.complete(system, raw, target.model).mapCatching { out ->
                ModelOutput.clean(out).ifEmpty { throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty answer") }
            }
        }
    }

    /** Speech to clean text. If cleanup fails everywhere, the raw transcript is still returned. */
    suspend fun dictate(
        audio: ByteArray,
        mimeType: String,
        prefs: DictationPrefs,
        appName: String?,
        privateField: Boolean = false,
        onStage: (DictationStage) -> Unit = {},
    ): Result<DictationResult> {
        val plan = plan(prefs, privateField)
        val failures = mutableListOf<FailedAttempt>()
        if (plan.singlePass != null && prefs.style != CleanupStyle.VERBATIM) {
            onStage(DictationStage.TRANSCRIBING)
            val start = now()
            plan.singlePass.transcribeAndClean(audio, mimeType, CleanupPrompt.build(prefs, appName), SttHints.from(prefs).languageHint)
                .onSuccess { r ->
                    if (r.clean.isNotBlank())
                        return Result.success(DictationResult(r.raw ?: r.clean, r.clean, plan.singlePass.id, null, true, emptyList(), now() - start))
                }
                .onFailure { failures += FailedAttempt(plan.singlePass.id, it) }
        }
        onStage(DictationStage.TRANSCRIBING)
        val sttStart = now()
        val stt = transcribe(plan, audio, mimeType, prefs).getOrElse { e ->
            return Result.failure(if (failures.isEmpty() || e !is AllProvidersFailedException) e
                else AllProvidersFailedException(failures + e.attempts))
        }
        val sttMs = now() - sttStart
        // a single-pass failure of the same provider that then transcribed fine is not worth a toast
        val sttFailures = failures.filter { it.providerId != stt.providerId } + stt.failed
        val willClean = !plan.cleanupOff && prefs.style != CleanupStyle.VERBATIM &&
            (plan.rules || CleanupPrompt.shouldClean(stt.value, prefs.style))
        if (willClean && !plan.rules) onStage(DictationStage.CLEANING)
        val cleanStart = now()
        val cleaned = cleanup(plan, stt.value, prefs, appName)
        val ok = cleaned?.getOrNull()
        var text = ok?.value ?: stt.value
        // without an LLM to rewrite the script, turn on-device Whisper's Devanagari into Hinglish
        if (prefs.hindiScript == HindiScript.ROMAN && (ok == null || plan.rules) && Transliterate.hasDevanagari(text))
            text = Transliterate.toRoman(text).let { if (plan.rules) RuleCleanup.clean(it) else it }
        return Result.success(
            DictationResult(
                raw = stt.value,
                text = text,
                sttProviderId = stt.providerId,
                cleanupProviderId = ok?.providerId,
                singlePass = false,
                fallbacks = sttFailures + (ok?.failed ?: emptyList()),
                sttMs = sttMs,
                cleanupMs = if (willClean) now() - cleanStart else 0,
            )
        )
    }

    /**
     * Voice editing: the recording is an instruction ("make this more polite") for [selected].
     * The result's [DictationResult.raw] is the spoken instruction, [DictationResult.text] the new text.
     * Needs an LLM, so it isn't available on-device or in private fields.
     */
    suspend fun edit(
        audio: ByteArray,
        mimeType: String,
        selected: String,
        prefs: DictationPrefs,
        onStage: (DictationStage) -> Unit = {},
    ): Result<DictationResult> {
        val plan = plan(prefs)
        if (plan.cleanup.isEmpty() || plan.onDevice) return Result.failure(NoProviderException())
        onStage(DictationStage.TRANSCRIBING)
        val sttStart = now()
        val instruction = transcribe(plan, audio, mimeType, prefs).getOrElse { return Result.failure(it) }
        val sttMs = now() - sttStart
        onStage(DictationStage.EDITING)
        val editStart = now()
        val edited = FallbackChain.run(plan.cleanup, { it.id }) { target ->
            target.provider.complete(EditPrompt.SYSTEM, EditPrompt.user(instruction.value, selected), target.model).mapCatching { out ->
                ModelOutput.clean(out).ifEmpty { throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty answer") }
            }
        }.getOrElse { return Result.failure(it) }
        return Result.success(
            DictationResult(instruction.value, edited.value, instruction.providerId, edited.providerId, false,
                instruction.failed + edited.failed, sttMs, now() - editStart)
        )
    }

    private fun now() = System.nanoTime() / 1_000_000
}
