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

    private fun startServer(
        fileResponses: Map<String, Pair<Int, String>> = mapOf(
            FILE_ID to (200 to "{\"status\":\"success\",\"download_url\":\"$SIGNED_URL\"}")
        )
    ): Pair<HttpServer, MutableList<String>> {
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
        server.createContext("/backend-anon/share/$SHARE_ID/file/") { exchange ->
            val path = exchange.requestURI.path
            paths += path
            fileEndpointCookieHeader = exchange.requestHeaders.getFirst("Cookie")
            fileEndpointAcceptHeader = exchange.requestHeaders.getFirst("Accept")
            val fileId = path.substringAfterLast('/')
            val (status, text) = fileResponses[fileId] ?: (404 to "")
            val body = text.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            if (body.isEmpty()) {
                exchange.sendResponseHeaders(status, -1)
                exchange.close()
            } else {
                exchange.sendResponseHeaders(status, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        server.start()
        return server to paths
    }

    private fun attachment(
        id: String,
        remoteUrl: String,
        status: ImageAttachmentStatus = ImageAttachmentStatus.PENDING
    ) = ChatImageAttachment(
        id = id,
        remoteUrl = remoteUrl,
        altText = id,
        status = status
    )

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

    @Test
    fun resolve_seedsShareOnceAndDeduplicatesPointers() {
        val session = ChatSession(
            id = "s3",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        attachment("a1", POINTER),
                        attachment("a2", SECOND_POINTER),
                        attachment("a3", POINTER)
                    )
                )
            )
        )

        val (server, paths) = startServer(
            mapOf(
                FILE_ID to (200 to "{\"status\":\"success\",\"download_url\":\"$SIGNED_URL\"}"),
                SECOND_FILE_ID to (200 to "{\"status\":\"success\",\"download_url\":\"$SECOND_SIGNED_URL\"}")
            )
        )
        try {
            val out = SharedImageAttachmentResolver(client(server.address.port)).resolve(session)

            val attachments = out.messages.single().attachments
            assertEquals(SIGNED_URL, attachments[0].remoteUrl)
            assertEquals(SECOND_SIGNED_URL, attachments[1].remoteUrl)
            assertEquals(SIGNED_URL, attachments[2].remoteUrl)
            assertEquals(1, paths.count { it == "/share/$SHARE_ID" })
            assertEquals(
                1,
                paths.count { it == "/backend-anon/share/$SHARE_ID/file/$FILE_ID" }
            )
            assertEquals(
                1,
                paths.count { it == "/backend-anon/share/$SHARE_ID/file/$SECOND_FILE_ID" }
            )
            assertEquals(3, paths.size)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun resolve_skipsNonPendingSharedImageAttachmentsWithoutRequests() {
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
            id = "s4",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        attachment("a1", POINTER, ImageAttachmentStatus.DOWNLOADED),
                        attachment("a2", SECOND_POINTER, ImageAttachmentStatus.FAILED)
                    )
                )
            )
        )

        val out = SharedImageAttachmentResolver(failingClient).resolve(session)

        val attachments = out.messages.single().attachments
        assertEquals(POINTER, attachments[0].remoteUrl)
        assertEquals(ImageAttachmentStatus.DOWNLOADED, attachments[0].status)
        assertEquals(SECOND_POINTER, attachments[1].remoteUrl)
        assertEquals(ImageAttachmentStatus.FAILED, attachments[1].status)
        assertEquals(emptyList<String>(), requestedPaths)
    }

    @Test
    fun resolve_keepsPointerWhenFileEndpointFailsOrReturnsMalformedJson() {
        val notFoundPointer = "shared-image://$SHARE_ID/$NOT_FOUND_FILE_ID"
        val serverErrorPointer = "shared-image://$SHARE_ID/$SERVER_ERROR_FILE_ID"
        val malformedPointer = "shared-image://$SHARE_ID/$MALFORMED_FILE_ID"
        val session = ChatSession(
            id = "s5",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        attachment("a1", notFoundPointer),
                        attachment("a2", serverErrorPointer),
                        attachment("a3", malformedPointer)
                    )
                )
            )
        )

        val (server, paths) = startServer(
            mapOf(
                NOT_FOUND_FILE_ID to (404 to ""),
                SERVER_ERROR_FILE_ID to (500 to ""),
                MALFORMED_FILE_ID to (200 to "not json {")
            )
        )
        try {
            val out = SharedImageAttachmentResolver(client(server.address.port)).resolve(session)

            val attachments = out.messages.single().attachments
            assertEquals(notFoundPointer, attachments[0].remoteUrl)
            assertEquals(serverErrorPointer, attachments[1].remoteUrl)
            assertEquals(malformedPointer, attachments[2].remoteUrl)
            assertEquals(1, paths.count { it == "/share/$SHARE_ID" })
            assertEquals(3, paths.count { it.startsWith("/backend-anon/share/$SHARE_ID/file/") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun resolve_keepsPointerWhenJsonBodyExceedsResponseCap() {
        val oversizedJson =
            "{\"status\":\"success\",\"download_url\":\"$SIGNED_URL\",\"pad\":\"" +
                "a".repeat(200_000) + "\"}"
        val session = ChatSession(
            id = "s6",
            title = "t",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            messages = listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.USER,
                    content = "",
                    attachments = listOf(
                        attachment("a1", POINTER)
                    )
                )
            )
        )

        val (server, _) = startServer(
            mapOf(
                FILE_ID to (200 to oversizedJson)
            )
        )
        try {
            val out = SharedImageAttachmentResolver(client(server.address.port)).resolve(session)

            val attachment = out.messages.single().attachments.single()
            assertEquals(POINTER, attachment.remoteUrl)
            assertEquals(ImageAttachmentStatus.PENDING, attachment.status)
        } finally {
            server.stop(0)
        }
    }

    private companion object {
        const val SHARE_ID = "6b2446b6-5a14-83e9-aa57-c3cad3416d14"
        const val FILE_ID = "file_00000000fa6481f4ba52a0103b445a76"
        const val SECOND_FILE_ID = "file_00000000fa6481f4ba52a0103b445a77"
        const val NOT_FOUND_FILE_ID = "file_00000000fa6481f4ba52a0103b445a78"
        const val SERVER_ERROR_FILE_ID = "file_00000000fa6481f4ba52a0103b445a79"
        const val MALFORMED_FILE_ID = "file_00000000fa6481f4ba52a0103b445a7a"
        const val POINTER = "shared-image://$SHARE_ID/$FILE_ID"
        const val SECOND_POINTER = "shared-image://$SHARE_ID/$SECOND_FILE_ID"
        const val SIGNED_URL = "https://sdmntprnortheu.oaiusercontent.com/files/test.webp?sig=abc"
        const val SECOND_SIGNED_URL =
            "https://sdmntprnortheu.oaiusercontent.com/files/test-2.webp?sig=def"
    }
}
