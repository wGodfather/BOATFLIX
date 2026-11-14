package com.nuvio.app.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.SerializationException
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.error_auth_email_not_confirmed
import nuvio.composeapp.generated.resources.error_auth_email_registered
import nuvio.composeapp.generated.resources.error_auth_invalid_credentials
import nuvio.composeapp.generated.resources.error_auth_invalid_email
import nuvio.composeapp.generated.resources.error_auth_weak_password
import nuvio.composeapp.generated.resources.error_generic
import nuvio.composeapp.generated.resources.error_invalid_response
import nuvio.composeapp.generated.resources.error_no_connection
import nuvio.composeapp.generated.resources.error_not_found
import nuvio.composeapp.generated.resources.error_rate_limited
import nuvio.composeapp.generated.resources.error_server
import nuvio.composeapp.generated.resources.error_timeout
import nuvio.composeapp.generated.resources.error_unauthorized
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** What kind of failure a Throwable represents, as far as the user is concerned. */
enum class UserErrorCategory {
    Cancelled,
    NoConnection,
    Timeout,
    ServerError,
    NotFound,
    Unauthorized,
    RateLimited,
    InvalidResponse,

    // Sign-in / sign-up failures; only produced by [classifyAuthError].
    InvalidCredentials,
    EmailAlreadyRegistered,
    EmailNotConfirmed,
    WeakPassword,
    InvalidEmail,

    /**
     * A plain IllegalStateException / IllegalArgumentException (error(), require(), check()) with a short
     * one-line message. App code uses these to carry an already localized message, so it is shown as is.
     */
    AppMessage,
    Generic,
}

/** Pure classification of [error] (and its causes); no resources involved. */
fun classifyUserError(error: Throwable): UserErrorCategory {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        classifySingleError(current)?.let { return it }
        val next = current.cause
        current = if (next === current) null else next
        depth++
    }
    return if (isAppMessage(error)) UserErrorCategory.AppMessage else UserErrorCategory.Generic
}

fun categoryForHttpStatus(status: Int): UserErrorCategory = when (status) {
    401, 403, 407 -> UserErrorCategory.Unauthorized
    404, 410 -> UserErrorCategory.NotFound
    408 -> UserErrorCategory.Timeout
    429 -> UserErrorCategory.RateLimited
    in 500..599 -> UserErrorCategory.ServerError
    else -> UserErrorCategory.Generic
}

/** Extracts a 4xx/5xx status code from typical exception messages, or null. */
fun httpStatusFromErrorMessage(message: String): Int? =
    STATUS_PATTERNS.firstNotNullOfOrNull { pattern ->
        pattern.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

/**
 * Category for a failed sign-in, sign-up or other account request. [errorCode], [statusCode] and [description]
 * are the fields of the Supabase RestException in the cause chain (the GoTrue error code such as
 * "invalid_credentials", the HTTP status and the server text); all null when no response arrived.
 * Null means nothing specific is known and the caller shows its own fallback text.
 */
fun classifyAuthError(
    error: Throwable,
    errorCode: String?,
    statusCode: Int?,
    description: String?,
): UserErrorCategory? {
    val code = errorCode?.trim()?.lowercase().orEmpty()
    val text = description?.lowercase().orEmpty()
    return when {
        // Older servers report an unconfirmed email as invalid_grant, so this is checked first.
        code == "email_not_confirmed" || "email not confirmed" in text -> UserErrorCategory.EmailNotConfirmed
        code == "invalid_credentials" || "invalid login credentials" in text -> UserErrorCategory.InvalidCredentials
        code in AUTH_EMAIL_EXISTS_CODES || AUTH_EMAIL_EXISTS_MARKERS.any { it in text } ->
            UserErrorCategory.EmailAlreadyRegistered
        code == "weak_password" || "password should" in text -> UserErrorCategory.WeakPassword
        code == "email_address_invalid" || "unable to validate email address" in text -> UserErrorCategory.InvalidEmail
        (code.startsWith("over_") && code.endsWith("_rate_limit")) ||
            statusCode == 429 ||
            RATE_LIMIT_MARKERS.any { it in text } -> UserErrorCategory.RateLimited
        statusCode != null -> if (statusCode in 500..599) UserErrorCategory.ServerError else null
        else -> when (val category = classifyUserError(error)) {
            UserErrorCategory.NoConnection,
            UserErrorCategory.Timeout,
            UserErrorCategory.ServerError,
            UserErrorCategory.RateLimited,
            UserErrorCategory.InvalidResponse -> category
            // Supabase reports every request that got no response as HttpRequestException.
            else -> if (hasCauseNamed(error, "HttpRequestException")) UserErrorCategory.NoConnection else null
        }
    }
}

/** String resource for a category, or null when the category has no fixed message. */
fun UserErrorCategory.messageResource(): StringResource? = when (this) {
    UserErrorCategory.NoConnection -> Res.string.error_no_connection
    UserErrorCategory.Timeout -> Res.string.error_timeout
    UserErrorCategory.ServerError -> Res.string.error_server
    UserErrorCategory.NotFound -> Res.string.error_not_found
    UserErrorCategory.Unauthorized -> Res.string.error_unauthorized
    UserErrorCategory.RateLimited -> Res.string.error_rate_limited
    UserErrorCategory.InvalidResponse -> Res.string.error_invalid_response
    UserErrorCategory.InvalidCredentials -> Res.string.error_auth_invalid_credentials
    UserErrorCategory.EmailAlreadyRegistered -> Res.string.error_auth_email_registered
    UserErrorCategory.EmailNotConfirmed -> Res.string.error_auth_email_not_confirmed
    UserErrorCategory.WeakPassword -> Res.string.error_auth_weak_password
    UserErrorCategory.InvalidEmail -> Res.string.error_auth_invalid_email
    UserErrorCategory.Cancelled,
    UserErrorCategory.AppMessage,
    UserErrorCategory.Generic -> null
}

/**
 * Localized text to show for this error, or null when nothing should be shown (cancellation).
 * Unclassified errors use [fallback].
 */
suspend fun Throwable.toUserMessage(fallback: StringResource = Res.string.error_generic): String? =
    resolveUserMessage { getString(fallback) }

/** Same as above, with an already resolved fallback text. */
suspend fun Throwable.toUserMessage(fallback: String): String? =
    resolveUserMessage { fallback }

private suspend fun Throwable.resolveUserMessage(fallback: suspend () -> String): String? {
    val category = classifyUserError(this)
    if (category == UserErrorCategory.Cancelled) return null
    if (category == UserErrorCategory.AppMessage) return message?.trim()
    val resource = category.messageResource() ?: return fallback()
    return getString(resource)
}

private fun classifySingleError(error: Throwable): UserErrorCategory? {
    val name = error::class.simpleName.orEmpty()
    val lower = error.message.orEmpty().lowercase()
    return when {
        error is TimeoutCancellationException ||
            name in TIMEOUT_TYPE_NAMES ||
            TIMEOUT_MARKERS.any { lower.contains(it) } -> UserErrorCategory.Timeout
        error is CancellationException || lower == "canceled" || lower == "cancelled" -> UserErrorCategory.Cancelled
        name in CONNECTION_TYPE_NAMES || CONNECTION_MARKERS.any { lower.contains(it) } -> UserErrorCategory.NoConnection
        else -> {
            val status = httpStatusFromErrorMessage(error.message.orEmpty())
            when {
                status != null -> categoryForHttpStatus(status)
                RATE_LIMIT_MARKERS.any { lower.contains(it) } -> UserErrorCategory.RateLimited
                error is SerializationException ||
                    isInvalidResponseTypeName(name) ||
                    INVALID_RESPONSE_MARKERS.any { lower.contains(it) } -> UserErrorCategory.InvalidResponse
                else -> null
            }
        }
    }
}

private fun isInvalidResponseTypeName(name: String): Boolean =
    (name.startsWith("Json") && name.endsWith("Exception")) ||
        name.contains("Serialization") ||
        name.contains("Decoding") ||
        name in INVALID_RESPONSE_TYPE_NAMES

private fun isAppMessage(error: Throwable): Boolean {
    if (error::class != IllegalStateException::class && error::class != IllegalArgumentException::class) return false
    val message = error.message?.trim().orEmpty()
    return message.isNotEmpty() &&
        message.length <= MAX_APP_MESSAGE_LENGTH &&
        '\n' !in message &&
        '{' !in message &&
        '<' !in message &&
        "://" !in message &&
        "Exception" !in message
}

private fun hasCauseNamed(error: Throwable, simpleName: String): Boolean {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current::class.simpleName == simpleName) return true
        val next = current.cause
        current = if (next === current) null else next
        depth++
    }
    return false
}

private const val MAX_CAUSE_DEPTH = 8
private const val MAX_APP_MESSAGE_LENGTH = 200

private val TIMEOUT_TYPE_NAMES = setOf(
    "SocketTimeoutException",
    "HttpRequestTimeoutException",
    "ConnectTimeoutException",
    "TimeoutException",
)

private val TIMEOUT_MARKERS = listOf("timed out", "timeout", "zaman aşımı")

private val CONNECTION_TYPE_NAMES = setOf(
    "UnknownHostException",
    "UnresolvedAddressException",
    "ConnectException",
    "NoRouteToHostException",
    "PortUnreachableException",
    "SocketException",
)

private val CONNECTION_MARKERS = listOf(
    "unable to resolve host",
    "no address associated with hostname",
    "nodename nor servname",
    "name or service not known",
    "no such host is known",
    "failed to connect",
    "network is unreachable",
    "connection refused",
    "connection reset",
    "software caused connection abort",
    "internet connection appears to be offline",
    "not connected to the internet",
    "could not connect to the server",
    "hostname could not be found",
    "network connection was lost",
)

private val RATE_LIMIT_MARKERS = listOf("rate limit", "too many requests")

private val AUTH_EMAIL_EXISTS_CODES = setOf("user_already_exists", "email_exists")

private val AUTH_EMAIL_EXISTS_MARKERS = listOf("already registered", "already been registered")

private val INVALID_RESPONSE_TYPE_NAMES = setOf(
    "MissingFieldException",
    "UnknownFieldException",
    "NoTransformationFoundException",
    "MalformedJsonException",
)

private val INVALID_RESPONSE_MARKERS = listOf(
    "unexpected json token",
    "malformed json",
    "incomplete response",
    "expected start of the object",
)

private val STATUS_PATTERNS = listOf(
    Regex("""\bHTTP(?:/\d(?:\.\d)?)?\s*(?:status\s*)?:?\s*([45]\d\d)\b""", RegexOption.IGNORE_CASE),
    Regex("""\bstatus(?:\s*code)?\s*[:=]?\s*([45]\d\d)\b""", RegexOption.IGNORE_CASE),
    Regex(
        """\b([45]\d\d)\s+(?:Bad Request|Unauthorized|Forbidden|Not Found|Gone|Request Timeout|Too Many Requests|Internal Server Error|Bad Gateway|Service Unavailable|Gateway Timeout)\b""",
        RegexOption.IGNORE_CASE,
    ),
    Regex("""\(([45]\d\d)\)"""),
)
