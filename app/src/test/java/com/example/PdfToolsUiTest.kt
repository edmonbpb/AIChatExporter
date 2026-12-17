package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.example.ui.screens.PdfToolsScreen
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
class PdfToolsUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun pdfToolsScreenShowsPersianLabeledCounterAndNoBareZero() {
        compose.setContent {
            MaterialTheme {
                PdfToolsScreen(usePersianDigits = true)
            }
        }

        compose.onNodeWithText("تعداد فایل انتخاب‌شده: ۰").assertExists()
        assertTrue(compose.onAllNodesWithText("0").fetchSemanticsNodes().isEmpty())
    }
}
