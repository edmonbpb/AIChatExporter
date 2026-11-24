package com.example.data.remote.provider

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer

object ProviderHttp {
  const val MAX_BODY_BYTES: Int = 1024 * 1024

  suspend fun execute(call: Call): ProviderHttpResponse =
    suspendCancellableCoroutine { continuation ->
      continuation.invokeOnCancellation { call.cancel() }

      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) {
              continuation.resumeWithException(e)
            }
          }

          override fun onResponse(call: Call, response: Response) {
            try {
              val result =
                response.use { res ->
                  val bodyText = readBoundedBody(res.body)
                  ProviderHttpResponse(
                    code = res.code,
                    headers = res.headers,
                    body = bodyText,
                  )
                }
              if (continuation.isActive) {
                continuation.resume(result)
              }
            } catch (ce: CancellationException) {
              throw ce
            } catch (t: Throwable) {
              if (continuation.isActive) {
                continuation.resumeWithException(t)
              }
            }
          }
        }
      )
    }

  private fun readBoundedBody(body: ResponseBody?): String {
    if (body == null) return ""
    return body.use { responseBody ->
      val source = responseBody.source()
      val buffer = Buffer()
      var remaining = MAX_BODY_BYTES.toLong()
      while (remaining > 0L) {
        val bytesRead = source.read(buffer, remaining)
        if (bytesRead == -1L) break
        remaining -= bytesRead
      }
      buffer.readUtf8()
    }
  }
}
