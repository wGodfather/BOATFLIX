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
        ).forEach { assertNotNull(it.messageResource(), it.name) }
    }
}
