package com.example.provider

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.repository.ProviderKeyMetadata
import com.example.ui.screens.settings.ProviderSettingsSection
import com.example.ui.viewmodel.ProviderUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ProviderSettingsUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun twoSameProviderKeysHaveIndependentControlsAndBuildTimeKeyIsHidden() {
        val key1 = ProviderKeyMetadata(
            keyRecordId = "gem-1",
            providerId = ProviderId.GEMINI,
            label = "کلید اول",
            origin = CredentialOrigin.USER,
            enabled = true,
            isEncrypted = true,
            createdAt = 1_000L,
            updatedAt = 1_000L
        )
        val key2 = ProviderKeyMetadata(
            keyRecordId = "gem-2",
            providerId = ProviderId.GEMINI,
            label = "کلید دوم",
            origin = CredentialOrigin.USER,
            enabled = false,
            isEncrypted = true,
            createdAt = 2_000L,
            updatedAt = 2_000L
        )
        val buildTimeKey = ProviderKeyMetadata(
            keyRecordId = "builtin:gemini",
            providerId = ProviderId.GEMINI,
            label = "Built-in Gemini",
            origin = CredentialOrigin.BUILD_TIME,
            enabled = true,
            isEncrypted = false,
            createdAt = 0L,
            updatedAt = 0L
        )

        var uiState by mutableStateOf(
            ProviderUiState(
                keys = listOf(key1, key2, buildTimeKey),
                activeProvider = ProviderId.GEMINI,
                selections = mapOf(ProviderId.GEMINI to "gem-1"),
                activeKey = key1
            )
        )
        val toggledCalls = mutableListOf<Pair<String, Boolean>>()
        val selectedCalls = mutableListOf<Pair<ProviderId, String?>>()
        val deletedCalls = mutableListOf<String>()
        val rescanCalls = mutableListOf<String>()

        compose.setContent {
            MaterialTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ProviderSettingsSection(
                        state = uiState,
                        onAddKey = { _, _, _ -> },
                        onSetKeyEnabled = { id, enabled ->
                            toggledCalls += id to enabled
                            uiState = uiState.copy(
                                keys = uiState.keys.map { if (it.keyRecordId == id) it.copy(enabled = enabled) else it }
                            )
                        },
                        onSelectActiveProvider = { provider ->
                            uiState = uiState.copy(activeProvider = provider)
                        },
                        onSelectKey = { provider, id ->
                            selectedCalls += provider to id
                            uiState = uiState.copy(selections = uiState.selections + (provider to id))
                        },
                        onDeleteKey = { id -> deletedCalls += id },
                        onRescanKey = { id -> rescanCalls += id }
                    )
                }
            }
        }

        compose.onNodeWithTag("provider_keys_card").assertIsDisplayed()

        // Build-time key must NEVER be rendered as a manageable key row
        compose.onNodeWithTag("provider_key_label_builtin:gemini").assertDoesNotExist()
        compose.onNodeWithTag("provider_key_enabled_builtin:gemini").assertDoesNotExist()
        compose.onNodeWithTag("provider_key_delete_builtin:gemini").assertDoesNotExist()

        // Both same-provider keys have independent controls
        compose.onNodeWithTag("provider_key_label_gem-1").assertTextContains("کلید اول")
        compose.onNodeWithTag("provider_key_label_gem-2").assertTextContains("کلید دوم")
        compose.onNodeWithTag("provider_key_enabled_gem-1").assertIsOn()
        compose.onNodeWithTag("provider_key_enabled_gem-2").assertIsOff()
        compose.onNodeWithTag("provider_key_active_gem-1").assertIsSelected()

        // Toggle second key independently
        compose.onNodeWithTag("provider_key_enabled_gem-2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("gem-2" to true), toggledCalls)
        compose.onNodeWithTag("provider_key_enabled_gem-2").assertIsOn()

        // Select second key as active
        compose.onNodeWithTag("provider_key_active_gem-2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(ProviderId.GEMINI to "gem-2"), selectedCalls)
        compose.onNodeWithTag("provider_key_active_gem-2").assertIsSelected()

        // Rescan second key
        compose.onNodeWithTag("scan_models_gem-2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("gem-2"), rescanCalls)

        // Delete requires confirmation dialog before invoking callback
        compose.onNodeWithTag("provider_key_delete_gem-1").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(deletedCalls.isEmpty())
        compose.onNodeWithText("حذف کلید").performClick()
        compose.waitForIdle()
        assertEquals(listOf("gem-1"), deletedCalls)
    }

    @Test
    fun savedSecretIsNeverPrefilledOrExposedInSemantics() {
        val secretValue = "sk-super-secret-value-987654"
        var addedSecret: String? = null

        compose.setContent {
            MaterialTheme {
                ProviderSettingsSection(
                    state = ProviderUiState(activeProvider = ProviderId.OPENAI),
                    onAddKey = { _, _, secret -> addedSecret = secret },
                    onSetKeyEnabled = { _, _ -> },
                    onSelectActiveProvider = {},
                    onSelectKey = { _, _ -> },
                    onDeleteKey = {},
                    onRescanKey = {}
                )
            }
        }

        // Secret input starts empty
        compose.onNodeWithTag("provider_key_secret_input").assertIsDisplayed()
        assertTrue(
            compose.onAllNodesWithText(secretValue, substring = true).fetchSemanticsNodes().isEmpty()
        )

        compose.onNodeWithTag("provider_key_label_input").performTextInput("کلید OpenAI")
        compose.onNodeWithTag("provider_key_secret_input").performTextInput(secretValue)
        compose.onNodeWithTag("add_provider_key_button").performClick()
        compose.waitForIdle()

        assertEquals(secretValue, addedSecret)
        // After adding, the secret must be cleared and never appear in semantics/text
        assertTrue(
            compose.onAllNodesWithText(secretValue, substring = true).fetchSemanticsNodes().isEmpty()
        )
    }
}
