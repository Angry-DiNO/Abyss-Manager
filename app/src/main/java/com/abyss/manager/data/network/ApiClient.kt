package com.abyss.manager.data.network

import com.abyss.manager.data.local.AuthMode
import com.abyss.manager.data.local.SecureStore
import com.abyss.manager.data.local.SettingsStore
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/** Sliding-window limiter: Abyss.to allows 1200 requests / 5 min / user; we stay under at 1100. */
class RateLimiter(private val max: Int = 1100, private val windowMs: Long = 5 * 60_000L) {
    private val stamps = ArrayDeque<Long>()

    @Throws(IOException::class)
    fun acquire() {
        while (true) {
            var waitMs = 0L
            synchronized(this) {
                val now = System.currentTimeMillis()
                while (stamps.isNotEmpty() && now - stamps.first() >= windowMs) stamps.removeFirst()
                if (stamps.size < max) {
                    stamps.addLast(now)
                    return
                }
                waitMs = windowMs - (now - stamps.first())
            }
            try {
                Thread.sleep(waitMs.coerceIn(50L, 5_000L))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Interrupted while waiting for rate limit")
            }
        }
    }
}

class AuthInterceptor(
    private val settings: SettingsStore,
    private val secure: SecureStore,
    private val sessionExpired: MutableSharedFlow<Unit>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val isLogin = req.url.encodedPath.endsWith("auth/login")
        val builder = req.newBuilder()
        val mode = settings.current.authMode
        if (mode == AuthMode.API_KEY) {
            val key = secure.apiKey
            if (!key.isNullOrBlank()) {
                builder.url(req.url.newBuilder().setQueryParameter("key", key).build())
            }
        } else if (!isLogin) {
            val token = secure.jwt
            if (!token.isNullOrBlank()) {
                if (secure.jwtExpired()) {
                    secure.clearJwt()
                    sessionExpired.tryEmit(Unit)
                    throw SessionExpiredException()
                }
                builder.header("Authorization", "Bearer $token")
            }
        }
        val response = chain.proceed(builder.build())
        if (response.code == 401 && mode == AuthMode.PROXY_JWT && !isLogin) {
            secure.clearJwt()
            sessionExpired.tryEmit(Unit)
        }
        return response
    }
}

/** Rate limiting + controlled exponential backoff for 429 / 5xx / IO failures. */
class RetryInterceptor(
    private val limiter: RateLimiter,
    private val maxRetries: Int = 3,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var attempt = 0
        while (true) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            limiter.acquire()
            try {
                val response = chain.proceed(request)
                val retryable = response.code == 429 || response.code in 500..599
                if (!retryable || attempt >= maxRetries || !replayable(request)) return response
                val delay = retryDelay(response, attempt)
                response.close()
                pause(delay)
            } catch (e: IOException) {
                if (e is SessionExpiredException || chain.call().isCanceled() ||
                    attempt >= maxRetries || !replayable(request)
                ) throw e
                pause(backoff(attempt))
            }
            attempt++
        }
    }

    private fun replayable(request: Request): Boolean {
        val body = request.body
        return body == null || !body.isOneShot()
    }

    private fun backoff(attempt: Int): Long = (1000L shl attempt).coerceAtMost(15_000L)

    private fun retryDelay(response: Response, attempt: Int): Long {
        val seconds = response.header("Retry-After")?.trim()?.toLongOrNull()
        return if (seconds != null) (seconds * 1000).coerceIn(500L, 30_000L) else backoff(attempt)
    }

    private fun pause(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted")
        }
    }
}

class ApiClient(
    private val settings: SettingsStore,
    private val secure: SecureStore,
    sessionExpired: MutableSharedFlow<Unit>,
) {
    private val limiter = RateLimiter()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .addInterceptor(AuthInterceptor(settings, secure, sessionExpired))
        .addInterceptor(RetryInterceptor(limiter))
        .build()

    /** Dedicated client for large streaming uploads: no overall call timeout. */
    val uploadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var cachedBase: String? = null
    private var cachedApi: AbyssApi? = null

    @Synchronized
    fun api(): AbyssApi {
        val base = normalizeBase(settings.current.apiBase)
        val existing = cachedApi
        if (existing != null && base == cachedBase) return existing
        val api = Retrofit.Builder()
            .baseUrl(base)
            .client(httpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AbyssApi::class.java)
        cachedBase = base
        cachedApi = api
        return api
    }

    companion object {
        const val DEFAULT_API_BASE = "https://api.abyss.to"
        const val DEFAULT_UPLOAD_BASE = "https://up.abyss.to"

        fun normalizeBase(input: String): String {
            var s = input.trim()
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
            if (!s.endsWith("/")) s += "/"
            return if (s.toHttpUrlOrNull() != null) s else "$DEFAULT_API_BASE/"
        }
    }
}
