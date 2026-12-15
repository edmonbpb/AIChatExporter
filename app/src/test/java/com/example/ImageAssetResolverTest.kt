package com.example

import com.example.data.model.PlatformPreset
import com.example.domain.parser.ImageAssetResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAssetResolverTest {

    // ---- directUrl ----

    @Test
    fun directUrlReturnsNullForNullBlankAndPointers() {
        assertNull(ImageAssetResolver.directUrl(null))
        assertNull(ImageAssetResolver.directUrl(""))
        assertNull(ImageAssetResolver.directUrl("   "))
        assertNull(ImageAssetResolver.directUrl("file-service://file-AAA"))
        assertNull(ImageAssetResolver.directUrl("sediment://file-AAA"))
    }

    @Test
    fun directUrlReturnsTrimmedHttpAndHttpsUrls() {
        assertEquals("https://example.com/a.png", ImageAssetResolver.directUrl("  https://example.com/a.png  "))
        assertEquals("http://example.com/b.jpg", ImageAssetResolver.directUrl("http://example.com/b.jpg"))
    }

    @Test
    fun directUrlAcceptsUppercaseHttpsScheme() {
        assertEquals("HTTPS://Example.com/a.png", ImageAssetResolver.directUrl("HTTPS://Example.com/a.png"))
    }

    // ---- chatGptFileId ----

    @Test
    fun chatGptFileIdExtractsIdFromFileServicePointer() {
        assertEquals("file-AAA", ImageAssetResolver.chatGptFileId("file-service://file-AAA"))
        assertEquals("file-AAA", ImageAssetResolver.chatGptFileId("  file-service://file-AAA  "))
    }

    @Test
    fun chatGptFileIdRejectsOtherSchemesBareIdsAndInvalidChars() {
        assertNull(ImageAssetResolver.chatGptFileId(null))
        assertNull(ImageAssetResolver.chatGptFileId(""))
        assertNull(ImageAssetResolver.chatGptFileId("sediment://file-AAA"))
        assertNull(ImageAssetResolver.chatGptFileId("file-AAA"))
        assertNull(ImageAssetResolver.chatGptFileId("file-service://"))
        assertNull(ImageAssetResolver.chatGptFileId("file-service://   "))
        assertNull(ImageAssetResolver.chatGptFileId("file-service://bad id"))
    }

    // ---- chatGptShareId ----

    @Test
    fun chatGptShareIdExtractsIdFromShareUrl() {
        assertEquals(
            "6b0461fe-3818-83e9-94f4-166149c06b79",
            ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79")
        )
    }

    @Test
    fun chatGptShareIdIgnoresQueryAndTrailingSlash() {
        assertEquals(
            "6b0461fe-3818-83e9-94f4-166149c06b79",
            ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79?ogimg=plain")
        )
        assertEquals(
            "6b0461fe-3818-83e9-94f4-166149c06b79",
            ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79/")
        )
        assertEquals(
            "6b0461fe-3818-83e9-94f4-166149c06b79",
            ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79/?ogimg=plain")
        )
    }

    @Test
    fun chatGptShareIdRejectsMissingOrInvalidIds() {
        assertNull(ImageAssetResolver.chatGptShareId(null))
        assertNull(ImageAssetResolver.chatGptShareId(""))
        assertNull(ImageAssetResolver.chatGptShareId("https://chatgpt.com/c/abc"))
        assertNull(ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/"))
        assertNull(ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/abc_123"))
        assertNull(ImageAssetResolver.chatGptShareId("https://chatgpt.com/share/abc.123"))
    }

    // ---- chatGptResolveUrl ----

    @Test
    fun chatGptResolveUrlBuildsExactEndpoint() {
        val expected = "https://chatgpt.com/backend-anon/files/download/file-AAA" +
            "?post_id=&shared_conversation_id=abc-123&inline=false&download_intent=false"
        val actual = ImageAssetResolver.chatGptResolveUrl("file-AAA", "abc-123")
        assertEquals(expected, actual)
        assertTrue(actual.contains("shared_conversation_id=abc-123"))
        assertTrue(actual.contains("post_id="))
        assertTrue(actual.contains("inline=false&download_intent=false"))
    }

    // ---- resolveDownloadUrl ----

    @Test
    fun resolveDownloadUrlReturnsDirectUrlWithoutCallingFetchJson() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "  https://cdn.example.com/direct.png  ",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "{\"download_url\":\"https://cdn.example.com/other.png\"}"
            }
        )
        assertEquals("https://cdn.example.com/direct.png", result)
        assertEquals(0, calls)
    }

    @Test
    fun resolveDownloadUrlResolvesChatGptPointerThroughEndpoint() {
        var calls = 0
        var requestedEndpoint: String? = null
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-service://file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { endpoint ->
                calls += 1
                requestedEndpoint = endpoint
                "{\"download_url\":\"https://cdn.example.com/a.png\"}"
            }
        )
        assertEquals("https://cdn.example.com/a.png", result)
        assertEquals(1, calls)
        assertEquals(
            ImageAssetResolver.chatGptResolveUrl("file-AAA", "abc-123"),
            requestedEndpoint
        )
    }

    @Test
    fun resolveDownloadUrlReturnsNullForMalformedJson() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-service://file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "not json {"
            }
        )
        assertNull(result)
        assertEquals(1, calls)
    }

    @Test
    fun resolveDownloadUrlRejectsNonHttpDownloadUrl() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-service://file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "{\"download_url\":\"ftp://x/a.png\"}"
            }
        )
        assertNull(result)
        assertEquals(1, calls)
    }

    @Test
    fun resolveDownloadUrlReturnsNullWhenFetchJsonReturnsNull() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-service://file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                null
            }
        )
        assertNull(result)
        assertEquals(1, calls)
    }

    @Test
    fun resolveDownloadUrlDoesNotCallFetchJsonForClaudePointer() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CLAUDE,
            remoteUrl = "file-service://file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "{\"download_url\":\"https://cdn.example.com/a.png\"}"
            }
        )
        assertNull(result)
        assertEquals(0, calls)
    }

    @Test
    fun resolveDownloadUrlDoesNotCallFetchJsonWithoutShareId() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-service://file-AAA",
            shareUrl = null,
            fetchJson = { _ ->
                calls += 1
                "{\"download_url\":\"https://cdn.example.com/a.png\"}"
            }
        )
        assertNull(result)
        assertEquals(0, calls)
    }

    @Test
    fun resolveDownloadUrlDoesNotCallFetchJsonForMissingFileId() {
        var calls = 0
        val result = ImageAssetResolver.resolveDownloadUrl(
            platform = PlatformPreset.CHATGPT,
            remoteUrl = "file-AAA",
            shareUrl = "https://chatgpt.com/share/abc-123",
            fetchJson = { _ ->
                calls += 1
                "{\"download_url\":\"https://cdn.example.com/a.png\"}"
            }
        )
        assertNull(result)
        assertEquals(0, calls)
    }
}
