package com.shortdramamaker.ai.core.network

import com.shortdramamaker.ai.core.common.AppError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

object ErrorMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun map(t: Throwable): AppError = when (t) {
        is IOException -> AppError.Offline
        is HttpException -> fromHttp(t.code(), t.response()?.errorBody()?.string())
        else -> AppError.Unknown()
    }

    fun fromHttp(code: Int, body: String?): AppError {
        val detail = runCatching { json.parseToJsonElement(body ?: "").jsonObject["detail"] }
            .getOrNull()
        val obj = detail as? JsonObject
        return when {
            code == 401 -> AppError.Unauthorized
            code == 402 && obj != null -> AppError.InsufficientCredits(
                obj["needed"]?.jsonPrimitive?.intOrNull ?: 0,
                obj["balance"]?.jsonPrimitive?.intOrNull ?: 0,
            )
            code == 422 && obj?.get("error")?.jsonPrimitive?.contentOrNull == "content_policy" ->
                AppError.ContentPolicy(obj["categories"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty())
            code == 503 -> AppError.NotConfigured
            code in 400..499 -> AppError.Validation(
                runCatching { detail?.jsonPrimitive?.content }.getOrNull()
                    ?: "That request couldn't be completed.",
            )
            else -> AppError.Server("The server had a problem. Please try again shortly.")
        }
    }
}
