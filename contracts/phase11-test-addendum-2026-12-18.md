# Phase 11 test addendum (2026-12-18) — injectable cookie jar + application-level test interceptor

Supersedes the test section of `contracts/phase11-shared-image-export-2026-12-18.md` section 4.
Measured facts:
- A network interceptor MUST call `chain.proceed()` exactly once; a fake network interceptor that
  just returns a `Response` makes OkHttp throw `IllegalStateException: network interceptor ... must
  call proceed() exactly once`, which the resolver's `runCatching` swallows into null.
- With an application interceptor the `Cookie` header is not visible (BridgeInterceptor adds it
  after application interceptors), but the `CookieJar` callbacks (`saveFromResponse`,
  `loadForRequest`) are observable.

## Files (owned by agent 11E only)

1. `app/src/main/java/com/example/domain/exporter/SharedImageAttachmentResolver.kt`
2. `app/src/test/java/com/example/SharedImageAttachmentResolverTest.kt`

Do not edit anything else. No gradle/adb/git. Run only
`powershell -NoProfile -ExecutionPolicy Bypass -File tools\verify.ps1 -Stage 3`.

## 1. `SharedImageAttachmentResolver.kt`

Make the jar injectable with the existing private jar as the default:

```kotlin
class SharedImageAttachmentResolver(
    private val httpClient: OkHttpClient,
    private val cookieJar: CookieJar = MemoryCookieJar()
) {
```

Inside `resolve(session)`, DELETE the line `val cookieJar = MemoryCookieJar()` (keep
`val sessionClient = httpClient.newBuilder().cookieJar(cookieJar).build()`). Everything else in
the class stays exactly as it is.

## 2. `SharedImageAttachmentResolverTest.kt`

Rewrite the `client()` helper and test 1 so they do not use network interceptors and do not assert
a `Cookie` request header:

- Change `.addNetworkInterceptor(` back to `.addInterceptor(` in BOTH `client()` and
  `failingClient` (test 2). Keep test 2 otherwise unchanged.
- Add a private recording jar class in the test file:

```kotlin
    private class RecordingJar : CookieJar {
        val saved = mutableListOf<Cookie>()
        val loadedFor = mutableListOf<String>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            saved.addAll(cookies)
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            loadedFor.add(url.toString())
            return saved.filter { it.matches(url) }
        }
    }
```

- Remove the fields `sharePageCookieHeader`, `fileEndpointCookieHeader`,
  `fileEndpointAcceptHeader` and their assignments/assertions.
- In `client()`'s interceptor: keep recording `requestedPaths` and the `when (path)` branches.
  For the share-page branch just record the path and return the 200 HTML response with
  `Set-Cookie: oai-did=test-did; Domain=chatgpt.com; Path=/` (drop the `sharePageCookieHeader`
  assignment). For the file branch record `fileEndpointAcceptHeader = request.header("Accept")`
  and return the same 200 JSON response. Keep the `else -> throw AssertionError(...)`.
- Keep one field `private var fileEndpointAcceptHeader: String? = null`.
- In `resolve_replacesSharedImagePointerWithFreshSignedUrl`:
  - create `val jar = RecordingJar()` and call
    `val out = SharedImageAttachmentResolver(client(), jar).resolve(session)`.
  - assertions, in this order:
    1. `assertTrue(jar.saved.any { it.name == "oai-did" && it.value == "test-did" })` with a
       descriptive message listing `jar.saved`.
    2. `assertTrue(jar.loadedFor.any { it == "https://chatgpt.com/backend-anon/share/$SHARE_ID/file/$FILE_ID" })`
       with a descriptive message listing `jar.loadedFor`.
    3. `assertEquals("application/json", fileEndpointAcceptHeader)`
    4. `assertEquals(SIGNED_URL, attachment.remoteUrl)`
    5. `assertEquals(ImageAttachmentStatus.PENDING, attachment.status)`
    6. `assertEquals("alt", attachment.altText)`
    7. the existing `requestedPaths` order assertion
       `listOf("/share/$SHARE_ID", "/backend-anon/share/$SHARE_ID/file/$FILE_ID")`.
- Add imports: `okhttp3.Cookie`, `okhttp3.CookieJar`, `okhttp3.HttpUrl`; remove `assertNull` if
  unused.

## Acceptance

- `tools\verify.ps1 -Stage 3` PASS with `findings=0`.
- Report exact edits and anything guessed.
