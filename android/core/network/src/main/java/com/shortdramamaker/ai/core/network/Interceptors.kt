package com.shortdramamaker.ai.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

class AuthInterceptor(private val tokens: AuthTokenProvider) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // OkHttp runs interceptors on its own background threads, so blocking here is safe.
        val token = runBlocking { tokens.token() }
        val req = chain.request().newBuilder().apply {
            if (token != null) header("Authorization", "Bearer $token")
            header("Accept", "application/json")
        }.build()
        return chain.proceed(req)
    }
}

/** On 401 refresh the Firebase token once and retry. */
class TokenRefreshAuthenticator(private val tokens: AuthTokenProvider) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null
        val fresh = runBlocking { tokens.token(forceRefresh = true) } ?: return null
        return response.request.newBuilder().header("Authorization", "Bearer $fresh").build()
    }
}
