package com.example

import com.example.data.model.ChatImageAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ImageAttachmentStatus
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.domain.exporter.SharedImageAttachmentResolver
import com.sun.net.httpserver.HttpServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class SharedImageAttachmentResolverTest {

    private var recordedShareCookie: String? = null
    private var fileEndpointCookieHeader: String? = null
    private var fileEndpointAcceptHeader: String? = null

    private fun startServer(): Pair<HttpServer, MutableList<String>> {
        val paths = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/share/$SHARE_ID") { exchange ->
            val path = exchange.requestURI.path
            paths += path
            val cookies = exchange.requestHeaders.getFirst("Cookie")
            recordedShareCookie = cookies
            val body = "<html></html>".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.responseHeaders.add("Set-Cookie", "oai-did=test-did; Path=/")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/backend-anon/share/$SHARE_ID/file/$FILE_ID") { exchange ->
            val path = exchange.requestURI.path
            paths += path
            fileEndpointCookieHeader = exchange.requestHeaders.getFirst("Cookie")
            fileEndpointAcceptHeader = exchange.requestHeaders.getFirst("Accept")
            val text = "{\"status\":\"success\",\"download_url\":\"$SIGNED_URL\"}"
            val body = text.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        return server to paths
    }

    private fun client(port: Int): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val rewritten = request.url.newBuilder()
                .scheme("http")
                .host("127.0.0.1")
                .port(port)
                .build()
            chain.proceed(request.newBuilder().url(rewritten).build())
        }
        .build()

    @Test
    fun resolve_replacesSharedImagePointerWithFreshSignedUrl() {
        val session = ChatSession(
            id = "s1",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        ChatImageAttachment(
                            id = "a1",
                            remoteUrl = POINTER,
                            altText = "alt",
                            status = ImageAttachmentStatus.PENDING
                        )
                    )
                )
            )
        )

        val (server, paths) = startServer()
        try {
            val out = SharedImageAttachmentResolver(client(server.address.port)).resolve(session)

            assertNull(recordedShareCookie)
            assertTrue(
                "file endpoint cookie was: $fileEndpointCookieHeader",
                fileEndpointCookieHeader.orEmpty().contains("oai-did=test-did")
            )
            assertEquals("application/json", fileEndpointAcceptHeader)
            val attachment = out.messages.single().attachments.single()
            assertEquals(SIGNED_URL, attachment.remoteUrl)
            assertEquals(ImageAttachmentStatus.PENDING, attachment.status)
            assertEquals("alt", attachment.altText)
            assertEquals(
                listOf("/share/$SHARE_ID", "/backend-anon/share/$SHARE_ID/file/$FILE_ID"),
                paths
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun resolve_leavesSessionWithoutSharedImagePointersUntouched() {
        val requestedPaths = mutableListOf<String>()
        val failingClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    requestedPaths += chain.request().url.encodedPath
                    throw AssertionError("unexpected request: ${chain.request().url}")
                }
            )
            .build()
        val session = ChatSession(
            id = "s2",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        ChatImageAttachment(
                            id = "a1",
                            remoteUrl = "https://example.com/a.png",
                            altText = "a",
                            status = ImageAttachmentStatus.PENDING
                        )
                    )
                ),
                ChatMessage(
                    id = "m2",
                    role = MessageRole.ASSISTANT,
                    content = "hi"
                )
            )
        )

        val out = SharedImageAttachmentResolver(failingClient).resolve(session)

        assertEquals("https://example.com/a.png", out.messages.first().attachments.single().remoteUrl)
        assertEquals(emptyList<String>(), requestedPaths)
    }

    private companion object {
        const val SHARE_ID = "6b2446b6-5a14-83e9-aa57-c3cad3416d14"
        const val FILE_ID = "file_00000000fa6481f4ba52a0103b445a76"
        const val POINTER = "shared-image://$SHARE_ID/$FILE_ID"
        const val SIGNED_URL = "https://sdmntprnortheu.oaiusercontent.com/files/test.webp?sig=abc"
    }
}
