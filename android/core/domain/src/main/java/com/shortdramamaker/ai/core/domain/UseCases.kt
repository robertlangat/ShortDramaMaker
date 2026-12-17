package com.shortdramamaker.ai.core.domain

import com.shortdramamaker.ai.core.common.AppError
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.model.CostEstimate
import com.shortdramamaker.ai.core.model.Job
import javax.inject.Inject

/** Checks the credit estimate before starting an expensive job, so the UI can show the
 * cost and stop early instead of failing on the server. */
class EstimateThenStartUseCase @Inject constructor(
    private val generation: GenerationRepository,
) {
    sealed interface Outcome {
        data class Started(val job: Job, val estimate: CostEstimate) : Outcome
        data class NeedsCredits(val estimate: CostEstimate) : Outcome
        data class Failed(val error: AppError) : Outcome
    }

    suspend operator fun invoke(
        operation: String,
        durationS: Double,
        projectId: String? = null,
        lipsync: Boolean = false,
        start: suspend () -> AppResult<Job>,
    ): Outcome {
        val est = when (val r = generation.estimate(operation, durationS, projectId, lipsync)) {
            is AppResult.Success -> r.data
            is AppResult.Failure -> return Outcome.Failed(r.error)
        }
        if (!est.sufficient) return Outcome.NeedsCredits(est)
        return when (val r = start()) {
            is AppResult.Success -> {
                generation.watchInBackground(r.data)
                Outcome.Started(r.data, est)
            }
            is AppResult.Failure -> Outcome.Failed(r.error)
        }
    }
}

/** Progress shown to the user comes only from real backend stage statuses. */
fun Job.stageSummary(): String = stages.firstOrNull { it.status == "running" }?.label
    ?: when (status) {
        "queued" -> "Waiting in queue…"
        "succeeded" -> "Done"
        "failed" -> "Failed"
        "cancelled" -> "Cancelled"
        else -> "Working…"
    }
