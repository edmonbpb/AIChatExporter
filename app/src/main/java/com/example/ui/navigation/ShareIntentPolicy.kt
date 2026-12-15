package com.example.ui.navigation

/**
 * Decides whether an incoming share belongs to this app and what text it carries.
 *
 * Browsers share links as `text/html` / `text/uri-list`, not only `text/plain`, and some send
 * `Spanned` extras, which `getStringExtra` silently dropped. Accepting every `text/*` share and
 * reading the extra as a `CharSequence` keeps those links from disappearing before import.
 */
internal object ShareIntentPolicy {

    fun accepts(action: String?, mimeType: String?): Boolean =
        action == android.content.Intent.ACTION_SEND &&
            mimeType != null &&
            mimeType.lowercase().startsWith("text/")

    fun sharedText(extraText: CharSequence?): String? =
        extraText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}
