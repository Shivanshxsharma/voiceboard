// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import kotlinx.coroutines.CancellationException

/** One provider that failed before another one succeeded (or before giving up). */
data class FailedAttempt(val providerId: String, val error: Throwable)

/** The value, which provider produced it, and who failed before it. */
data class ChainResult<T>(val value: T, val providerId: String, val failed: List<FailedAttempt>) {
    /** True when the first choice failed and a backup was used; the keyboard shows a toast then. */
    val usedFallback get() = failed.isNotEmpty()
}

/** Every candidate failed. [attempts] is in the order they were tried. */
class AllProvidersFailedException(val attempts: List<FailedAttempt>) :
    Exception("all providers failed: " + attempts.joinToString { "${it.providerId}: ${it.error.message}" }) {
    /** The error worth showing: the first provider's (usually the one the user picked). */
    val primaryError: Throwable? get() = attempts.firstOrNull()?.error
}

class NoProviderException : Exception("no provider is set up")

object FallbackChain {
    /**
     * Tries [candidates] in order until one succeeds. Any failure (bad key, 429, timeout, network,
     * server error…) moves on to the next candidate. Cancellation is never swallowed.
     */
    suspend fun <P, T> run(
        candidates: List<P>,
        idOf: (P) -> String,
        call: suspend (P) -> Result<T>,
    ): Result<ChainResult<T>> {
        if (candidates.isEmpty()) return Result.failure(NoProviderException())
        val failed = mutableListOf<FailedAttempt>()
        for (candidate in candidates) {
            val result = try {
                call(candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            result.onSuccess { return Result.success(ChainResult(it, idOf(candidate), failed.toList())) }
            result.onFailure { failed += FailedAttempt(idOf(candidate), it) }
        }
        return Result.failure(AllProvidersFailedException(failed))
    }

    /**
     * Primary first, then (if fallback is on) the others in the user's order, then any remaining ones.
     * With fallback off, only the primary is ever used: the user may have turned fallback off precisely
     * so their voice never goes to another provider.
     */
    fun order(primary: String?, userOrder: List<String>, eligible: List<String>, fallback: Boolean): List<String> {
        val result = mutableListOf<String>()
        if (primary != null && primary in eligible) result += primary
        if (!fallback) return result
        (userOrder + eligible).forEach { if (it in eligible && it !in result) result += it }
        return result
    }
}
