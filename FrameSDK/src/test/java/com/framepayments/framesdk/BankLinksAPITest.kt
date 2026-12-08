package com.framepayments.framesdk

import com.framepayments.framesdk.banklinks.BankLinkObjects
import com.framepayments.framesdk.banklinks.BankLinkRequests
import com.framepayments.framesdk.banklinks.BankLinksAPI
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BankLinksAPITest {
    private lateinit var mockWebServer: MockWebServer

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        FrameNetworking.mainApiUrl = mockWebServer.url("/").toString()
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun testCreateBankLink() = runBlocking {
        val responseBody = """
            {"id":"bl_123","object":"bank_link","account_id":"acc_123","payment_method_id":null,
             "status":"pending","institution_name":"Chase","last_four":"6789",
             "created":1745107200,"updated":1745107200,"livemode":false}
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))

        val request = BankLinkRequests.CreateBankLinkRequest(
            account = "acc_123",
            connectionId = "conn_1"
        )
        val (result, error) = BankLinksAPI.createBankLink(request)

        assertNotNull(result)
        assertNull(error)
        assertEquals("bl_123", result?.id)
        assertNull(result?.paymentMethodId)
        assertEquals(BankLinkObjects.BankLinkStatus.PENDING, result?.status)

        val recorded = mockWebServer.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/bank_links", recorded.requestUrl?.encodedPath)
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("\"account\":\"acc_123\""))
        assertTrue(body.contains("\"connection_id\":\"conn_1\""))
    }

    @Test
    fun testGetBankLinkWith() = runBlocking {
        val responseBody = """
            {"id":"bl_123","object":"bank_link","account_id":"acc_123","payment_method_id":"pm_123",
             "status":"verified","institution_name":"Chase","last_four":"6789",
             "created":1745107200,"updated":1745107200,"livemode":false}
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))

        val (result, error) = BankLinksAPI.getBankLinkWith("bl_123")

        assertNotNull(result)
        assertNull(error)
        assertEquals("pm_123", result?.paymentMethodId)
        assertEquals(BankLinkObjects.BankLinkStatus.VERIFIED, result?.status)

        val recorded = mockWebServer.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1/bank_links/bl_123", recorded.requestUrl?.encodedPath)
    }

    @Test
    fun testWaitForPaymentMethodSucceeds() = runBlocking {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"bl_123","object":"bank_link","account_id":"acc_123","payment_method_id":null,
                   "status":"pending","created":1,"updated":1,"livemode":false}"""
            )
        )
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"bl_123","object":"bank_link","account_id":"acc_123","payment_method_id":"pm_99",
                   "status":"verified","created":1,"updated":1,"livemode":false}"""
            )
        )

        val (result, error) = BankLinksAPI.waitForPaymentMethod(
            bankLinkId = "bl_123",
            timeoutMs = 5_000,
            intervalMs = 10
        )

        assertNotNull(result)
        assertNull(error)
        assertEquals("pm_99", result?.paymentMethodId)
    }

    @Test
    fun testWaitForPaymentMethodTimesOut() = runBlocking {
        // Always pending — exhaust timeout.
        repeat(5) {
            mockWebServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"id":"bl_123","object":"bank_link","account_id":"acc_123","payment_method_id":null,
                       "status":"pending","created":1,"updated":1,"livemode":false}"""
                )
            )
        }

        val (result, error) = BankLinksAPI.waitForPaymentMethod(
            bankLinkId = "bl_123",
            timeoutMs = 50,
            intervalMs = 20
        )

        assertNotNull(error)
        assertTrue(error is NetworkingError.ServerError)
        assertTrue(
            (error as NetworkingError.ServerError).errorDescription.contains(
                "verification is still pending"
            )
        )
        // Latest pending snapshot may still be returned alongside the timeout error.
        assertTrue(result == null || result.paymentMethodId == null)
    }

    @Test
    fun testBankLinkingUnavailableDetected() = runBlocking {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(422)
                .setBody("""{"code":"bank_linking_unavailable","error":"Unprocessable Entity"}""")
        )

        val request = BankLinkRequests.CreateBankLinkRequest(
            account = "acc_123",
            connectionId = "conn_1"
        )
        val (result, error) = BankLinksAPI.createBankLink(request)

        assertNull(result)
        assertNotNull(error)
        assertTrue(error!!.isBankLinkingUnavailable)
        assertEquals("bank_linking_unavailable", error.errorCode)
        assertFalse(NetworkingError.UnknownError.isBankLinkingUnavailable)
    }

    @Test
    fun testGetBankLinkWithEmptyId() = runBlocking {
        val (result, error) = BankLinksAPI.getBankLinkWith("")
        assertNull(result)
        assertNull(error)
    }
}
