package com.example

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression test for the stale save hints in `MainViewModel.kt`.
 *
 * The top-bar Save button was removed in commit 745a423, so no user-facing
 * string may tell the user to press a Save button «در نوار بالا». Both hints
 * (local-backup-archive error and distillation success with no record) must
 * instead point at the real save paths: Workspace or Library.
 */
class CreateLocalBackupHintTest {

    @Test
    fun mainViewModelSourceHasNoStaleTopBarSaveHint() {
        val source = mainViewModelSource()

        assertFalse(
            "MainViewModel.kt must not mention «نوار بالا» (the top-bar Save button was removed)",
            source.contains("نوار بالا")
        )
        assertTrue(
            "MainViewModel.kt save hints must point at «در محیط کار یا کتابخانه»",
            source.contains("در محیط کار یا کتابخانه")
        )
    }

    /** `MainViewModel.kt` found by walking up from the working directory, as `HardExitTest` does. */
    private fun mainViewModelSource(): String =
        productionSource("src/main/java/com/example/ui/viewmodel/MainViewModel.kt")

    /** Any production file, read the same way: walk up trying `<dir>/<relative>` and `<dir>/app/<relative>`. */
    private fun productionSource(relative: String): String {
        var dir: File? = File(".").absoluteFile
        var source: File? = null
        while (dir != null && source == null) {
            val direct = File(dir, relative)
            val nested = File(dir, "app/$relative")
            if (direct.isFile) {
                source = direct
            } else if (nested.isFile) {
                source = nested
            }
            dir = dir.parentFile
        }
        val file: File = source
            ?: error("$relative was not found walking up from ${File(".").absolutePath}")
        return file.readText()
    }
}
