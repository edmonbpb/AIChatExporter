package com.example.exporter

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ExportFormat
import com.example.domain.exporter.ExportTarget
import com.example.ui.screens.ExportStudioScreen
import com.example.ui.screens.PdfTargetChoiceDialog
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ExportTargetUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var application: Application
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            compose.runOnIdle { viewModel.viewModelScope.cancel() }
        }
    }

    @Test
    fun pdfTargetDialogOffersComputerAndPhoneChoices() {
        var computerChosen = false
        var phoneChosen = false
        var dismissed = false

        compose.setContent {
            MaterialTheme {
                PdfTargetChoiceDialog(
                    onSelectComputer = { computerChosen = true },
                    onSelectPhone = { phoneChosen = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        compose.onNodeWithTag("pdf_target_dialog").assertIsDisplayed()
        compose.onNodeWithText("برای کامپیوتر").assertIsDisplayed().performClick()
        assertTrue(computerChosen)
        assertFalse(phoneChosen)
        assertFalse(dismissed)

        computerChosen = false
        compose.onNodeWithText("برای گوشی").assertIsDisplayed().performClick()
        assertTrue(phoneChosen)
        assertFalse(computerChosen)
    }

    @Test
    fun clickingPdfExportOpensTargetDialogBeforeCreatingAnyFile() {
        viewModel = MainViewModel(application)
        viewModel.rawInputText.value = "User: سلام\nAssistant: درود"
        viewModel.parseAndLoadTranscript()
        compose.waitUntil(timeoutMillis = 5_000) {
            viewModel.activeSession.value?.messages?.isNotEmpty() == true
        }
        compose.runOnIdle {
            viewModel.setExportFormat(ExportFormat.PDF)
        }

        compose.setContent {
            MaterialTheme {
                ExportStudioScreen(viewModel)
            }
        }

        compose.onNodeWithTag("execute_export_btn").performScrollTo().performClick()
        compose.onNodeWithTag("pdf_target_dialog").assertIsDisplayed()
        compose.onNodeWithText("برای کامپیوتر").assertIsDisplayed()
        compose.onNodeWithText("برای گوشی").assertIsDisplayed()
        assertNull(viewModel.exportState.value.lastExportedRecord)
        assertFalse(viewModel.exportState.value.isExporting)
    }

    @Test
    fun phonePdfWithoutValidPageSizeIsRejectedWithPersianError() {
        viewModel = MainViewModel(application)
        viewModel.rawInputText.value = "User: سلام\nAssistant: درود"
        viewModel.parseAndLoadTranscript()
        compose.waitUntil(timeoutMillis = 5_000) {
            viewModel.activeSession.value?.messages?.isNotEmpty() == true
        }

        compose.runOnIdle {
            viewModel.setExportFormat(ExportFormat.PDF)
            viewModel.performExport(target = ExportTarget.PHONE, pdfPageSize = null)
        }

        val state = viewModel.exportState.value
        assertFalse(state.isExporting)
        assertNull(state.lastExportedRecord)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("گوشی"))
    }
}
