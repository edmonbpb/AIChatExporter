package com.example

import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.graphics.Typeface
import com.example.ui.navigation.ShareIntentPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Share acceptance and text reading, checked against the pure [ShareIntentPolicy] helper that
 * MainActivity calls. `Intent.ACTION_SEND` is the literal string below, so the action comparison
 * does not depend on the Android framework.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareIntentPolicyTest {

    private val send = "android.intent.action.SEND"

    @Test
    fun plainTextSharesAreAccepted() {
        assertTrue(ShareIntentPolicy.accepts(send, "text/plain"))
    }

    @Test
    fun htmlSharesFromBrowsersAreAccepted() {
        assertTrue(ShareIntentPolicy.accepts(send, "text/html"))
    }

    @Test
    fun mimeTypeMatchingIsCaseInsensitive() {
        assertTrue(ShareIntentPolicy.accepts(send, "TEXT/URI-LIST"))
    }

    @Test
    fun imageSharesAreRejected() {
        assertFalse(ShareIntentPolicy.accepts(send, "image/*"))
        assertFalse(ShareIntentPolicy.accepts(send, "image/png"))
    }

    @Test
    fun nullMimeOrActionIsRejected() {
        assertFalse(ShareIntentPolicy.accepts(send, null))
        assertFalse(ShareIntentPolicy.accepts(null, "text/plain"))
        assertFalse(ShareIntentPolicy.accepts(null, null))
    }

    @Test
    fun aDifferentActionIsRejected() {
        assertFalse(ShareIntentPolicy.accepts("android.intent.action.VIEW", "text/plain"))
    }

    @Test
    fun sharedTextIsTrimmedAndBlankIsRejected() {
        assertEquals("hello", ShareIntentPolicy.sharedText("  hello \n"))
        assertNull(ShareIntentPolicy.sharedText("   "))
        assertNull(ShareIntentPolicy.sharedText(null))
    }

    @Test
    fun sharedTextAcceptsASpannableStringBuilder() {
        val spanned = SpannableStringBuilder("  a spanned link  ")
        spanned.setSpan(StyleSpan(Typeface.BOLD), 2, 9, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
        assertEquals("a spanned link", ShareIntentPolicy.sharedText(spanned))
    }
}
