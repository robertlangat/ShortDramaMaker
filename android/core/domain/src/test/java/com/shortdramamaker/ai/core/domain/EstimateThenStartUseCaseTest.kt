package com.shortdramamaker.ai.core.domain

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.model.CostEstimate
import com.shortdramamaker.ai.core.model.Job
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimateThenStartUseCaseTest {
    private val repo = mockk<GenerationRepository>(relaxed = true)
    private val job = Job(id = "j1", type = "quick_generate", status = "queued")

    @Test fun doesNotStartWhenCreditsAreInsufficient() = runTest {
        coEvery { repo.estimate(any(), any(), any(), any()) } returns
            AppResult.Success(CostEstimate("quick_generate", 90, emptyMap(), 10, false))
        var started = false
        val out = EstimateThenStartUseCase(repo)("quick_generate", 30.0) {
            started = true; AppResult.Success(job)
        }
        assertTrue(out is EstimateThenStartUseCase.Outcome.NeedsCredits)
        assertTrue(!started)
    }

    @Test fun startsAndWatchesWhenAffordable() = runTest {
        coEvery { repo.estimate(any(), any(), any(), any()) } returns
            AppResult.Success(CostEstimate("quick_generate", 9, emptyMap(), 100, true))
        val out = EstimateThenStartUseCase(repo)("quick_generate", 30.0) { AppResult.Success(job) }
        assertTrue(out is EstimateThenStartUseCase.Outcome.Started)
        coVerify { repo.watchInBackground(job) }
    }
}
