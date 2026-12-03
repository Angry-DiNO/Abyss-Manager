package com.abyss.manager.data.network

import com.abyss.manager.util.obj
import com.abyss.manager.util.str
import com.google.gson.JsonParser
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException

class SessionExpiredException : IOException("Session expired")

enum class ErrorKind {
    NOT_CONFIGURED, INVALID_CREDENTIALS, SESSION_EXPIRED, QUOTA_EXHAUSTED, FILE_TOO_LARGE,
    UNSUPPORTED_FILE, NETWORK, INTERRUPTED, REMOTE_IMPORT, NOT_FOUND, PERMISSION_DENIED,
    RATE_LIMITED, SERVER, UNKNOWN
}

class ApiException(
    val kind: ErrorKind,
    val userMessage: String,
    val httpCode: Int? = null,
    val detail: String? = null,
    cause: Throwable? = null,
) : Exception(userMessage, cause) {

    val retryable: Boolean
        get() = kind in setOf(
            ErrorKind.NETWORK, ErrorKind.INTERRUPTED, ErrorKind.RATE_LIMITED,
            ErrorKind.SERVER, ErrorKind.UNKNOWN, ErrorKind.REMOTE_IMPORT
        )

    val needsLogin: Boolean
        get() = kind == ErrorKind.INVALID_CREDENTIALS || kind == ErrorKind.SESSION_EXPIRED ||
            kind == ErrorKind.NOT_CONFIGURED

    companion object {
        private fun extractDetail(body: String?): String? {
            if (body.isNullOrBlank()) return null
            val parsed = try {
                JsonParser.parseString(body).obj()?.str("message", "error", "detail")
            } catch (e: Exception) {
                null
            }
            return (parsed ?: body).take(200)
        }

        fun fromHttp(code: Int, body: String?): ApiException {
            val detail = extractDetail(body)
            val lower = detail?.lowercase().orEmpty()
            return when {
                code == 401 -> ApiException(
                    ErrorKind.INVALID_CREDENTIALS,
                    "Your credentials are invalid or have expired. Check your API key or sign in again.",
                    code, detail
                )
                code == 403 && (lower.contains("quota") || lower.contains("limit")) -> ApiException(
                    ErrorKind.QUOTA_EXHAUSTED, "Upload or storage quota exhausted.", code, detail
                )
                code == 403 -> ApiException(
                    ErrorKind.PERMISSION_DENIED, "Permission denied for this action.", code, detail
                )
                code == 404 -> ApiException(ErrorKind.NOT_FOUND, "Not found. It may have been deleted.", code, detail)
                code == 413 -> ApiException(ErrorKind.FILE_TOO_LARGE, "The file is larger than your account allows.", code, detail)
                code == 415 -> ApiException(ErrorKind.UNSUPPORTED_FILE, "This file type is not supported.", code, detail)
                code == 429 -> ApiException(
                    ErrorKind.RATE_LIMITED, "Too many requests. Please wait a moment and try again.", code, detail
                )
                code in 500..599 -> ApiException(
                    ErrorKind.SERVER, "Abyss.to had a server problem (HTTP $code). Try again shortly.", code, detail
                )
                else -> ApiException(
                    ErrorKind.UNKNOWN, detail ?: "Request failed (HTTP $code).", code, detail
                )
            }
        }

        fun from(t: Throwable): ApiException = when (t) {
            is ApiException -> t
            is CancellationException -> throw t
            is SessionExpiredException -> ApiException(
                ErrorKind.SESSION_EXPIRED, "Your session expired. Please sign in again.", cause = t
            )
            is UnknownHostException, is ConnectException, is SocketTimeoutException -> ApiException(
                ErrorKind.NETWORK, "Network problem. Check your connection and try again.", cause = t
            )
            is IOException -> ApiException(
                ErrorKind.INTERRUPTED, "The connection was interrupted. Try again.", cause = t
            )
            else -> ApiException(ErrorKind.UNKNOWN, t.message ?: "Unexpected error.", cause = t)
        }
    }
}
