package com.shortdramamaker.ai.core.data

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.network.ErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun <T> safeCall(block: suspend () -> T): AppResult<T> = withContext(Dispatchers.IO) {
    try {
        AppResult.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        AppResult.Failure(ErrorMapper.map(t))
    }
}
