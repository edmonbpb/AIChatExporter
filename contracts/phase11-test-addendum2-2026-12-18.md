# Phase 11 test addendum 2 (2026-12-18) — real local HTTP server for the cookie test

Supersedes section 2 of `contracts/phase11-test-addendum-2026-12-18.md`.

Why: an application interceptor that returns a Response without `chain.proceed()` bypasses
OkHttp's `BridgeInterceptor`, so the `CookieJar` never sees `saveFromResponse`/`loadForRequest`;
a network interceptor must call `proceed()`. The only faithful offline test is a real local HTTP
server that the test client reaches through a URL-rewriting application interceptor.

## File (owned by agent 11F only)

- `app/src/test/java/com/example/SharedImageAttachmentResolverTest.kt`

Do not touch `SharedImageAttachmentResolver.kt` (its constructor already accepts
`cookieJar: CookieJar = MemoryCookieJar()`). Do not edit anything else. No gradle/adb/git.
Run only `powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`.

## Test design

`java.net.InetSocketAddress` and `com.sun.net.httpserver.HttpServer` are JDK classes, available in
JVM unit tests.

Helper inside the test class:

```kotlin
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
```

Fields on the test class: `private var recordedShareCookie: String? = null`,
`private var fileEndpointCookieHeader: String? = null`,
`private var fileEndpointAcceptHeader: String? = null`.

Client helper:

```kotlin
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
```

Notes: the server binds the cookie to host `127.0.0.1` because the `Set-Cookie` has no `Domain`;
the rewritten URL is also `127.0.0.1`, so `BridgeInterceptor` loads and sends it on the second
request. The resolver itself still builds the real `https://chatgpt.com/...` URLs; the interceptor
only redirects them to the local server.

## Test 1 `resolve_replacesSharedImagePointerWithFreshSignedUrl`

1. `val (server, paths) = startServer()`
2. inside `try { ... } finally { server.stop(0) }`:
   - build the session exactly as before (pointer attachment, CHATGPT platform).
   - `val out = SharedImageAttachmentResolver(client(server.address.port)).resolve(session)`
   - assertions in this order:
     1. `assertEquals(null, recordedShareCookie)`
     2. `assertTrue("file endpoint cookie was: $fileEndpointCookieHeader", fileEndpointCookieHeader.orEmpty().contains("oai-did=test-did"))`
     3. `assertEquals("application/json", fileEndpointAcceptHeader)`
     4. attachment `remoteUrl == SIGNED_URL`, `status == ImageAttachmentStatus.PENDING`, `altText == "alt"`
     5. `assertEquals(listOf("/share/$SHARE_ID", "/backend-anon/share/$SHARE_ID/file/$FILE_ID"), paths)`

## Test 2 `resolve_leavesSessionWithoutSharedImagePointersUntouched`

Keep as it is now (failing application interceptor); replace any reference to the old shared
`requestedPaths` list with its own local list if necessary. No network and no server.

## Imports

Remove unused `okhttp3.Cookie`, `okhttp3.CookieJar`, `okhttp3.HttpUrl`, `RecordingJar` (delete the
inner class), `Protocol`, `MediaType`, `toResponseBody` if no longer used. Add
`com.sun.net.httpserver.HttpServer`, `java.net.InetSocketAddress`, `org.junit.Assert.assertNull`.

## Acceptance

- `tools\verify.ps1 -Stage 3` PASS with `findings=0`.
- Report exact edits and anything guessed.
