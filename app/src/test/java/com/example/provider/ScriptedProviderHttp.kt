package com.example.provider

import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource

class TrackingResponseBody(
  private val content: ByteArray,
  private val mediaType: MediaType? = "application/json".toMediaType(),
) : ResponseBody() {
  val closed = AtomicBoolean(false)

  override fun contentType(): MediaType? = mediaType

  override fun contentLength(): Long = content.size.toLong()

  override fun source(): BufferedSource = Buffer().write(content)

  override fun close() {
    closed.set(true)
    super.close()
  }
}

object ScriptedProviderHttp {
  fun clientWithInterceptor(block: (Request, Call) -> Response): OkHttpClient =
    OkHttpClient.Builder()
      .addInterceptor { chain -> block(chain.request(), chain.call()) }
      .build()

  fun response(
    request: Request,
    code: Int = 200,
    headers: Headers = Headers.headersOf(),
    body: ResponseBody = TrackingResponseBody(ByteArray(0)),
  ): Response =
    Response.Builder()
      .request(request)
      .protocol(Protocol.HTTP_1_1)
      .code(code)
      .message("OK")
      .headers(headers)
      .body(body)
      .build()

  fun request(url: String = "https://example.invalid/v1/test"): Request =
    Request.Builder().url(url).get().build()
}
