package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ResumeDraftStore
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.MessageRole
import com.example.data.model.PlatformPreset
import com.example.data.model.TextDirection
import com.example.ui.components.AppScreen
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ShareDraftRaceTest {

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        application.getSharedPreferences("aichat_auth_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(application.filesDir, "resume_draft.json").delete()
        File(application.filesDir, "resume_draft.json.tmp").delete()
    }

    private fun seedDraft(id: String): ChatSession {
        val createdAt = 1_760_000_000_000L
        val session = ChatSession(
            id = id,
            title = "گفتگوی آزمایشی",
            platform = PlatformPreset.CHATGPT,
            modelName = "ChatGPT",
            createdAt = createdAt,
            updatedAt = createdAt,
            messages = listOf(
                ChatMessage(
                    id = "$id-msg-1",
                    role = MessageRole.USER,
                    content = "hello",
                    timestamp = createdAt,
                    modelTag = null,
                    direction = TextDirection.RTL,
                    reasoning = null,
                    codeSnippets = emptyList()
                ),
                ChatMessage(
                    id = "$id-msg-2",
                    role = MessageRole.ASSISTANT,
                    content = "world",
                    timestamp = createdAt + 1000L,
                    modelTag = null,
                    direction = TextDirection.RTL,
                    reasoning = null,
                    codeSnippets = emptyList()
                )
            )
        )
        ResumeDraftStore(application).save(session)
        return session
    }

    private fun newViewModel(): MainViewModel =
        MainViewModel(application, FakeAccountService(), InMemoryKeyStorage())

    private fun settleMainLooperUntilDone(model: MainViewModel, timeoutMs: Long = 2_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (model.currentScreen.value == AppScreen.WORKSPACE) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun activeExtractionBlocksDraftRestore() {
        seedDraft("active-extraction-draft")
        val model = newViewModel()
        try {
            model.isExtractingUrl.value = true
            settleMainLooperUntilDone(model)
            assertEquals(AppScreen.IMPORT, model.currentScreen.value)
            assertNull(model.activeSession.value)
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test
    fun heldShareBlocksDraftRestore() {
        seedDraft("held-share-draft")
        val model = newViewModel()
        try {
            model.holdIncomingShare("https://chatgpt.com/share/6b0461fe-3818-83e9-94f4-166149c06b79")
            settleMainLooperUntilDone(model)
            assertEquals(AppScreen.IMPORT, model.currentScreen.value)
            assertNull(model.activeSession.value)
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test
    fun draftStillRestoresWhenNothingIsHappening() {
        val draft = seedDraft("plain-draft")
        val model = newViewModel()
        try {
            settleMainLooperUntilDone(model, timeoutMs = 3_000L)
            assertEquals(AppScreen.WORKSPACE, model.currentScreen.value)
            assertEquals(draft.id, model.activeSession.value?.id)
        } finally {
            model.viewModelScope.cancel()
        }
    }
}
