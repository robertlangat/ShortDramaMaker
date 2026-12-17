package com.shortdramamaker.ai.core.domain

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.model.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as CoJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Small helper that ViewModels use to follow one job and react when it finishes. */
class JobTracker(private val scope: CoroutineScope, private val repo: GenerationRepository) {
    private val _job = MutableStateFlow<Job?>(null)
    val job: StateFlow<Job?> = _job
    private var running: CoJob? = null

    fun track(job: Job, onDone: (Job) -> Unit = {}) {
        _job.value = job
        running?.cancel()
        running = scope.launch {
            repo.observe(job.id).collect { r ->
                if (r is AppResult.Success) {
                    _job.value = r.data
                    if (r.data.isTerminal) onDone(r.data)
                }
            }
        }
    }

    fun cancel() = scope.launch { _job.value?.let { repo.cancel(it.id) } }
    fun clear() { running?.cancel(); _job.value = null }
}
