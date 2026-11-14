package com.nuvio.app.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

// Stand-ins with the same simple names as the platform / library exceptions the classifier recognises.
private class UnknownHostException(message: String) : Exception(message)
private class SocketTimeoutException(message: String) : Exception(message)
private class HttpRequestTimeoutException(message: String) : Exception(message)
private class JsonDecodingException(message: String) : Exception(message)
private class HttpRequestException(message: String) : Exception(message)

class UserFacingErrorTest {
    @Test
    fun `cancellation shows nothing`() {
        assertEquals(UserErrorCategory.Cancelled, classifyUserError(CancellationException("Job was cancelled")))
        assertEquals(UserErrorCategory.Cancelled, classifyUserError(Exception("Canceled")))
        assertNull(UserErrorCategory.Cancelled.messageResource())
    }

    @Test
    fun `host and connection failures are no connection`() {
        assertEquals(
            UserErrorCategory.NoConnection,
            classifyUserError(UnknownHostException("Unable to resolve host \"api.trakt.tv\": No address associated with hostname")),
        )
        assertEquals(UserErrorCategory.NoConnection, classifyUserError(Exception("Failed to connect to /10.0.0.1:443")))
        assertEquals(
            UserErrorCategory.NoConnection,
            classifyUserError(Exception("The Internet connection appears to be offline.")),
        )
    }

    @Test
    fun `timeouts are classified before cancellation`() {
        assertEquals(UserErrorCategory.Timeout, classifyUserError(SocketTimeoutException("Read failed")))
        assertEquals(UserErrorCategory.Timeout, classifyUserError(HttpRequestTimeoutException("Request expired")))
        assertEquals(UserErrorCategory.Timeout, classifyUserError(CancellationException("Request timeout has expired")))
    }

    @Test
    fun `http status in message maps to category`() {
        assertEquals(UserErrorCategory.NotFound, classifyUserError(IllegalStateException("İstek HTTP 404 hatası ile başarısız oldu")))
        assertEquals(UserErrorCategory.ServerError, classifyUserError(Exception("MDBList request failed (HTTP 500)")))
        assertEquals(
            UserErrorCategory.Unauthorized,
            classifyUserError(Exception("Client request(GET https://example.com/a) invalid: 401 Unauthorized. Text: \"\"")),
        )
        assertEquals(UserErrorCategory.RateLimited, classifyUserError(IllegalStateException("Failed to load Trakt related titles (429)")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(IllegalStateException("Request failed (HTTP 400)")))
    }

    @Test
    fun `status code helpers`() {
        assertEquals(UserErrorCategory.Unauthorized, categoryForHttpStatus(403))
        assertEquals(UserErrorCategory.NotFound, categoryForHttpStatus(410))
        assertEquals(UserErrorCategory.Timeout, categoryForHttpStatus(408))
        assertEquals(UserErrorCategory.ServerError, categoryForHttpStatus(502))
        assertEquals(UserErrorCategory.Generic, categoryForHttpStatus(400))
        assertEquals(503, httpStatusFromErrorMessage("Server error(GET https://example.com: 503 Service Unavailable. Text: x"))
        assertNull(httpStatusFromErrorMessage("Failed for https://example.com/404/page"))
    }

    @Test
    fun `rate limit text is rate limited`() {
        assertEquals(UserErrorCategory.RateLimited, classifyUserError(IllegalStateException("Trakt rate limit reached")))
    }

    @Test
    fun `parse failures are invalid response`() {
        assertEquals(UserErrorCategory.InvalidResponse, classifyUserError(SerializationException("Field 'id' is required")))
        assertEquals(UserErrorCategory.InvalidResponse, classifyUserError(JsonDecodingException("Unexpected JSON token at offset 0")))
        assertEquals(UserErrorCategory.InvalidResponse, classifyUserError(Exception("MDBList returned an incomplete response")))
    }

    @Test
    fun `cause chain is inspected`() {
        val wrapped = RuntimeException("wrapper", UnknownHostException("Unable to resolve host"))
        assertEquals(UserErrorCategory.NoConnection, classifyUserError(wrapped))
    }

    @Test
    fun `short app messages are kept and technical ones are not`() {
        assertEquals(UserErrorCategory.AppMessage, classifyUserError(IllegalArgumentException("Geçerli bir eklenti URL adresi gir")))
        assertEquals(UserErrorCategory.AppMessage, classifyUserError(IllegalStateException("Trakt list not found")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(IllegalStateException("Bad url https://example.com")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(IllegalStateException("line one\nline two")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(IllegalStateException("{\"status\":\"error\"}")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(RuntimeException("Something odd")))
        assertEquals(UserErrorCategory.Generic, classifyUserError(Exception()))
        assertNull(UserErrorCategory.Generic.messageResource())
        assertNull(UserErrorCategory.AppMessage.messageResource())
    }

    @Test
    fun `every concrete category has a message`() {
        listOf(
            UserErrorCategory.NoConnection,
            UserErrorCategory.Timeout,
            UserErrorCategory.ServerError,
            UserErrorCategory.NotFound,
            UserErrorCategory.Unauthorized,
            UserErrorCategory.RateLimited,
            UserErrorCategory.InvalidResponse,
            UserErrorCategory.InvalidCredentials,
            UserErrorCategory.EmailAlreadyRegistered,
            UserErrorCategory.EmailNotConfirmed,
            UserErrorCategory.WeakPassword,
            UserErrorCategory.InvalidEmail,
        ).forEach { assertNotNull(it.messageResource(), it.name) }
    }

    private val restFailure = Exception("Supabase rest failure")

    @Test
    fun `auth error codes map to sign-in and sign-up messages`() {
        assertEquals(
            UserErrorCategory.InvalidCredentials,
            classifyAuthError(restFailure, "invalid_credentials", 400, "Invalid login credentials"),
        )
        // Servers without error_code: the client falls back to the HTTP reason as the code.
        assertEquals(
            UserErrorCategory.InvalidCredentials,
            classifyAuthError(restFailure, "Bad Request", 400, "Invalid login credentials"),
        )
        assertEquals(
            UserErrorCategory.EmailNotConfirmed,
            classifyAuthError(restFailure, "email_not_confirmed", 400, "Email not confirmed"),
        )
        assertEquals(
            UserErrorCategory.EmailNotConfirmed,
            classifyAuthError(restFailure, "invalid_grant", 400, "Email not confirmed"),
        )
        assertEquals(
            UserErrorCategory.EmailAlreadyRegistered,
            classifyAuthError(restFailure, "user_already_exists", 422, "User already registered"),
        )
        assertEquals(
            UserErrorCategory.EmailAlreadyRegistered,
            classifyAuthError(restFailure, "email_exists", 422, "A user with this email address has already been registered"),
        )
        assertEquals(
            UserErrorCategory.WeakPassword,
            classifyAuthError(restFailure, "weak_password", 422, "Password should be at least 8 characters."),
        )
        assertEquals(
            UserErrorCategory.InvalidEmail,
            classifyAuthError(restFailure, "email_address_invalid", 400, "Email address is invalid"),
        )
        assertEquals(
            UserErrorCategory.InvalidEmail,
            classifyAuthError(restFailure, "validation_failed", 400, "Unable to validate email address: invalid format"),
        )
    }

    @Test
    fun `auth rate limits and server failures`() {
        assertEquals(
            UserErrorCategory.RateLimited,
            classifyAuthError(restFailure, "over_request_rate_limit", 429, "Request rate limit reached"),
        )
        assertEquals(
            UserErrorCategory.RateLimited,
            classifyAuthError(restFailure, "over_email_send_rate_limit", 429, "email rate limit exceeded"),
        )
        assertEquals(UserErrorCategory.RateLimited, classifyAuthError(restFailure, "Unknown Error", 429, ""))
        assertEquals(
            UserErrorCategory.ServerError,
            classifyAuthError(restFailure, "unexpected_failure", 500, "Error sending confirmation email"),
        )
        // Unknown server answers use the screen fallback; a 401 never asks to sign in again on the sign-in screen.
        assertNull(classifyAuthError(restFailure, "signup_disabled", 422, "Signups not allowed for this instance"))
        assertNull(classifyAuthError(restFailure, "Unauthorized", 401, "Invalid API key"))
    }

    @Test
    fun `auth failures without a response`() {
        assertEquals(
            UserErrorCategory.NoConnection,
            classifyAuthError(UnknownHostException("Unable to resolve host \"example.supabase.co\""), null, null, null),
        )
        assertEquals(
            UserErrorCategory.NoConnection,
            classifyAuthError(
                HttpRequestException("HTTP request to https://example.supabase.co/auth/v1/token (POST) failed with message: "),
                null,
                null,
                null,
            ),
        )
        assertEquals(
            UserErrorCategory.NoConnection,
            classifyAuthError(RuntimeException("wrapper", HttpRequestException("failed")), null, null, null),
        )
        assertEquals(
            UserErrorCategory.Timeout,
            classifyAuthError(HttpRequestTimeoutException("Request timeout has expired"), null, null, null),
        )
        // Short library messages are never shown on the sign-in screen.
        assertNull(classifyAuthError(IllegalStateException("Auth plugin is not installed"), null, null, null))
        assertNull(classifyAuthError(RuntimeException("Something odd"), null, null, null))
    }
}
