package com.shortdramamaker.ai.core.common

/** Outcome of a repository call, with errors already mapped to user-presentable messages. */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

sealed class AppError(open val message: String) {
    data object Offline : AppError("Can't reach the Short Drama Maker server. Check your internet connection and try again.")
    data object Unauthorized : AppError("Please sign in again.")
    data class InsufficientCredits(val needed: Int, val balance: Int) :
        AppError("You need $needed credits but have $balance.")
    data class ContentPolicy(val categories: List<String>) :
        AppError("This request can't be generated because it breaks our content rules.")
    data class Validation(override val message: String) : AppError(message)
    data class Server(override val message: String) : AppError(message)
    data object NotConfigured : AppError("This feature isn't available yet.")
    data class Unknown(override val message: String = "Something went wrong. Please try again.") :
        AppError(message)
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data))
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(block: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) block(data)
    return this
}

inline fun <T> AppResult<T>.onFailure(block: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) block(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.data
