package com.example.provider

import com.example.data.remote.provider.ProviderHttp
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProviderHttpTest {

  @Test
  fun executeReturnsCodeHeadersAndBodyAndClosesResponse() = runBlocking {
    val trackedBody = TrackingResponseBody("""{"ok":true}""".toByteArray(Charsets.UTF_8))
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(
          request = req,
          code = 200,
          headers = Headers.headersOf("x-test", "value"),
          body = trackedBody,
        )
      }

    val response = ProviderHttp.execute(client.newCall(ScriptedProviderHttp.request()))
    assertEquals(200, response.code)
    assertEquals("value", response.headers["x-test"])
    assertEquals("""{"ok":true}""", response.body)
    assertTrue("ResponseBody must be closed", trackedBody.closed.get())
  }

  @Test
  fun executeCapsBodyAtOneMiB() = runBlocking {
    val oversized = ByteArray(ProviderHttp.MAX_BODY_BYTES + 256_000) { 'a'.code.toByte() }
    val trackedBody = TrackingResponseBody(oversized)
    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, _ ->
        ScriptedProviderHttp.response(request = req, code = 200, body = trackedBody)
      }

    val response = ProviderHttp.execute(client.newCall(ScriptedProviderHttp.request()))
    assertEquals(ProviderHttp.MAX_BODY_BYTES, response.body.toByteArray(Charsets.UTF_8).size)
    assertTrue("ResponseBody must be closed", trackedBody.closed.get())
  }

  @Test
  fun cancellingCoroutineCancelsUnderlyingOkHttpCall() = runBlocking {
    val callStarted = CountDownLatch(1)
    val callObservedCancel = AtomicBoolean(false)
    val interceptorDone = CountDownLatch(1)

    val client =
      ScriptedProviderHttp.clientWithInterceptor { req, call ->
        callStarted.countDown()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!call.isCanceled() && System.nanoTime() < deadline) {
          Thread.sleep(10)
        }
        callObservedCancel.set(call.isCanceled())
        interceptorDone.countDown()
        throw IOException("cancelled")
      }

    val call = client.newCall(ScriptedProviderHttp.request())
    val deferred = async(Dispatchers.Default) { ProviderHttp.execute(call) }

    assertTrue("Call should start", callStarted.await(3, TimeUnit.SECONDS))
    deferred.cancel()

    try {
      deferred.await()
      fail("Expected CancellationException")
    } catch (_: CancellationException) {
      // Expected
    }

    assertTrue("Interceptor should finish", interceptorDone.await(3, TimeUnit.SECONDS))
    assertTrue("OkHttp call should be cancelled", call.isCanceled())
    assertTrue("Call cancellation should be observed", callObservedCancel.get())
  }
}
