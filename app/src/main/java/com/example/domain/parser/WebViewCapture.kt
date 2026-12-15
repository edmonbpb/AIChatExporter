package com.example.domain.parser

import com.example.data.model.ChatSession
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import org.json.JSONObject

/**
 * Pure JVM protocol shared by the Android WebView runner and the extractor.
 *
 * The runner registers a JS bridge under [BRIDGE_NAME], injects [HOOK_SCRIPT] to record raw
 * stream chunks, then calls [collectScript] on a timer. The page posts a capture message back
 * through that bridge; [parseMessage] validates it, [looksComplete] decides when polling can stop,
 * and [assemble] turns the captured content into a session without touching any Android API.
 */
internal object WebViewCapture {

    const val BRIDGE_NAME = "AIChatExporter"
    const val MAX_CHUNK_CHARS = 4_000_000
    const val MAX_DOM_CHARS = 12_000_000

    /**
     * Installs a wrapper around `ReadableStreamDefaultController.prototype.enqueue` once per page.
     * The wrapper records the controller and chunk before delegating to the original function, keeps
     * the original for restoration, never touches the DOM, and never throws into the page.
     */
    val HOOK_SCRIPT: String = """
        (function() {
          try {
            if (window.__aicxHookInstalled) return;
            window.__aicxHookInstalled = true;
            var Controller = window.ReadableStreamDefaultController;
            if (!Controller || !Controller.prototype || typeof Controller.prototype.enqueue !== 'function') return;
            var original = Controller.prototype.enqueue;
            window.__aicxRestoreEnqueue = original;
            Controller.prototype.enqueue = function(chunk) {
              try {
                if (!window.__aicxChunks) window.__aicxChunks = [];
                if (window.__aicxChunks.length < 2000) {
                  window.__aicxChunks.push({ controller: this, chunk: chunk });
                }
              } catch (e) {}
              return original.apply(this, arguments);
            };
          } catch (e) {}
        })();
    """.trimIndent()

    /**
     * Builds the polling script. It reads the chunks the hook recorded for the active router stream,
     * decodes them to text, reads the rendered DOM, computes the readiness flag, and posts one
     * capture message through the bridge. It returns nothing and swallows any page error.
     */
    fun collectScript(
        maxChunkChars: Int = MAX_CHUNK_CHARS,
        maxDomChars: Int = MAX_DOM_CHARS
    ): String = """
        (function() {
          try {
            var controller = window.__reactRouterContext && window.__reactRouterContext.streamController;
            var recorded = window.__aicxChunks;
            var joinedChunks = '';
            if (controller && recorded && recorded.length) {
              var parts = [];
              var decoder = null;
              try { decoder = new TextDecoder('utf-8'); } catch (e) { decoder = null; }
              for (var i = 0; i < recorded.length; i++) {
                var entry = recorded[i];
                if (!entry || entry.controller !== controller) continue;
                var chunk = entry.chunk;
                var text = '';
                if (typeof chunk === 'string') {
                  text = chunk;
                } else if (chunk instanceof Uint8Array || chunk instanceof ArrayBuffer) {
                  try { text = decoder ? decoder.decode(chunk) : ''; } catch (e) { text = ''; }
                } else {
                  try { text = String(chunk); } catch (e) { text = ''; }
                }
                parts.push(text);
              }
              joinedChunks = parts.join('');
            }
            if (joinedChunks.length > $maxChunkChars) joinedChunks = joinedChunks.slice(0, $maxChunkChars);
            var dom = document.documentElement ? document.documentElement.outerHTML : '';
            if (dom.length > $maxDomChars) dom = dom.slice(0, $maxDomChars);
            var ready = joinedChunks.length > 0;
            if (!ready) {
              try {
                ready = !!document.querySelector('script#octane-conversation-transcript, [data-turn], [data-test-render-count], [data-message-author-role], #__NEXT_DATA__');
              } catch (e) { ready = false; }
            }
            var payload = { type: 'capture', title: document.title || '', chunks: joinedChunks, dom: dom, ready: ready };
            if (window.AIChatExporter && typeof window.AIChatExporter.postMessage === 'function') {
              window.AIChatExporter.postMessage(JSON.stringify(payload));
            }
          } catch (e) {}
        })();
    """.trimIndent()

    data class CapturePayload(
        val title: String?,
        val chunks: String?,
        val dom: String?,
        val ready: Boolean
    )

    /**
     * Validates one bridge message. Missing keys return an empty string from `optString`, so every
     * field is checked for blankness rather than null. Unknown message types, empty payloads and
     * malformed JSON all return null instead of throwing.
     */
    fun parseMessage(
        message: String?,
        maxChunkChars: Int = MAX_CHUNK_CHARS,
        maxDomChars: Int = MAX_DOM_CHARS
    ): CapturePayload? {
        if (message.isNullOrBlank()) return null
        val json = runCatching { JSONObject(message) }.getOrNull() ?: return null

        val type = json.optString("type", "")
        if (type.isNotBlank() && type != "capture") return null

        val rawChunks = json.optString("chunks", "")
        val chunks = rawChunks.takeIf { it.isNotBlank() }?.take(maxChunkChars)
        val rawDom = json.optString("dom", "")
        val dom = rawDom.takeIf { it.isNotBlank() }?.take(maxDomChars)
        val title = json.optString("title", "").trim().takeIf { it.isNotBlank() }
        val ready = json.optBoolean("ready", false) || chunks != null

        if (chunks == null && dom == null) return null
        return CapturePayload(title = title, chunks = chunks, dom = dom, ready = ready)
    }

    /** True when a bridge message is a complete-enough capture and polling can stop. */
    fun looksComplete(message: String?): Boolean = parseMessage(message)?.ready == true

    private fun isUsable(session: ChatSession?): Boolean =
        session != null &&
            session.messages.any { it.role == MessageRole.USER } &&
            session.messages.any { it.role == MessageRole.ASSISTANT }

    /**
     * Builds a session from a capture message. The stream chunks are tried first: every non-blank
     * line is one turbo-stream flat array, and the first line that yields a usable conversation wins.
     * Only when no chunk line produced a usable session is the rendered DOM handed to [parseHtml].
     * A DOM result is accepted only when it carries both sides of the exchange.
     */
    fun assemble(
        message: String?,
        platform: PlatformPreset,
        cleanUrl: String,
        parseHtml: (String) -> ChatSession?
    ): ChatSession? {
        val payload = parseMessage(message) ?: return null

        if (payload.chunks != null) {
            val lines = payload.chunks
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(400)
            for (line in lines) {
                val decoded = runCatching { ChatGptStreamDecoder.decodeTurboStream(line) }.getOrNull() ?: continue
                val session = runCatching { SharedLinkExtractor.sessionFromTurns(decoded, cleanUrl) }.getOrNull()
                if (isUsable(session)) return session
            }
        }

        if (payload.dom != null) {
            val session = runCatching { parseHtml(payload.dom) }.getOrNull()
            if (isUsable(session)) return session
        }

        return null
    }
}
