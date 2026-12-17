package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.ExportFormat
import com.example.data.model.ExportRecord
import com.example.domain.bidi.BidiEngine
import com.example.domain.exporter.DownloadsPublisher
import com.example.domain.exporter.FileShareHelper
import com.example.domain.pdf.PdfToolEngine
import com.example.domain.pdf.PdfToolPlanner
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PDF_ERROR_PREFIX = "خطا: "
private const val PDF_DONE_PREFIX = "انجام شد: "

private data class PdfToolOption(val key: String, val label: String)

private val pdfToolOptions = listOf(
    PdfToolOption("merge", "ادغام چند PDF"),
    PdfToolOption("extract", "جداسازی صفحات"),
    PdfToolOption("rotate", "چرخش صفحات"),
    PdfToolOption("compress", "فشرده‌سازی PDF"),
    PdfToolOption("numbers", "شماره‌گذاری صفحات"),
    PdfToolOption("watermark", "واترمارک متنی"),
    PdfToolOption("images", "تبدیل تصویر به PDF")
)

private data class PdfToolOutcome(
    val record: ExportRecord? = null,
    val message: String
)

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
}.getOrNull()

@Composable
fun PdfToolsScreen(
    modifier: Modifier = Modifier,
    usePersianDigits: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTool by remember { mutableStateOf(0) }
    var pickedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pageSelection by remember { mutableStateOf("") }
    var rotateText by remember { mutableStateOf("") }
    var compressText by remember { mutableStateOf("") }
    var watermarkText by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var resultRecord by remember { mutableStateOf<ExportRecord?>(null) }

    val pdfSingleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            pickedUris = listOf(uri)
        }
    }
    val pdfMultipleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        pickedUris = uris
    }
    val imagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        pickedUris = uris
    }

    Card(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("pdf_tools_screen"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = "ابزارهای PDF",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))

            pdfToolOptions.forEachIndexed { index, tool ->
                val selected = index == selectedTool
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("pdf_tool_${tool.key}")
                        .clickable {
                            if (selectedTool != index) {
                                selectedTool = index
                                pickedUris = emptyList()
                                message = null
                                resultRecord = null
                            }
                        },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                ) {
                    Text(
                        text = tool.label,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val selectedKey = pdfToolOptions[selectedTool].key
            when (selectedKey) {
                "merge" -> Button(
                    onClick = { pdfMultipleLauncher.launch(arrayOf("application/pdf")) },
                    enabled = !isWorking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("انتخاب چند فایل PDF")
                }
                "images" -> Button(
                    onClick = { imagesLauncher.launch("image/*") },
                    enabled = !isWorking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("انتخاب تصاویر")
                }
                else -> Button(
                    onClick = { pdfSingleLauncher.launch(arrayOf("application/pdf")) },
                    enabled = !isWorking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("انتخاب فایل PDF")
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            val selectedCount = if (usePersianDigits) {
                BidiEngine.toPersianDigits(pickedUris.size.toString())
            } else {
                pickedUris.size.toString()
            }
            Text(
                text = "تعداد فایل انتخاب‌شده: $selectedCount",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            when (selectedKey) {
                "extract" -> OutlinedTextField(
                    value = pageSelection,
                    onValueChange = { pageSelection = it },
                    label = { Text("شماره صفحات (مثلاً 1-3,5)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_pages_input")
                )
                "rotate" -> OutlinedTextField(
                    value = rotateText,
                    onValueChange = { rotateText = it },
                    label = { Text("درجه چرخش (90، 180 یا 270)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_rotate_input")
                )
                "compress" -> OutlinedTextField(
                    value = compressText,
                    onValueChange = { compressText = it },
                    label = { Text("کیفیت فشرده‌سازی (30 تا 100)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_compress_input")
                )
                "watermark" -> OutlinedTextField(
                    value = watermarkText,
                    onValueChange = { watermarkText = it },
                    label = { Text("متن واترمارک") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_watermark_input")
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = runTool@{
                    val toolKey = pdfToolOptions[selectedTool].key
                    val uris = pickedUris.toList()
                    if (toolKey == "images") {
                        if (uris.isEmpty()) {
                            message = "ابتدا تصاویر را انتخاب کنید."
                            return@runTool
                        }
                    } else if (uris.isEmpty()) {
                        message = "ابتدا یک فایل PDF انتخاب کنید."
                        return@runTool
                    }

                    val pagesInput = pageSelection
                    if (toolKey == "extract" && pagesInput.isBlank()) {
                        message = "شماره صفحات معتبر نیست."
                        return@runTool
                    }

                    val rotation = when (toolKey) {
                        "rotate" -> PdfToolPlanner.rotateDegreesOrNull(rotateText)
                        else -> null
                    }
                    if (toolKey == "rotate" && rotation == null) {
                        message = "درجه چرخش باید 90، 180 یا 270 باشد."
                        return@runTool
                    }

                    val compression = if (toolKey == "compress") {
                        if (compressText.isBlank()) {
                            70
                        } else {
                            val parsed = compressText.trim().toIntOrNull()
                            if (parsed == null || parsed !in 30..100) {
                                message = "کیفیت فشرده‌سازی باید بین 30 تا 100 باشد."
                                return@runTool
                            }
                            parsed
                        }
                    } else {
                        70
                    }

                    val watermark = watermarkText
                    if (toolKey == "watermark" && watermark.isBlank()) {
                        message = "متن واترمارک را وارد کنید."
                        return@runTool
                    }

                    val rotateDegrees = rotation ?: 0
                    scope.launch {
                        isWorking = true
                        message = null
                        resultRecord = null
                        try {
                            val outcome = withContext(Dispatchers.IO) {
                                val tempFiles = mutableListOf<File>()
                                try {
                                    val inputDir = File(context.cacheDir, "pdf_tools_in")
                                    inputDir.mkdirs()
                                    val inputs = uris.mapIndexed { index, uri ->
                                        val extension = if (toolKey == "images") "img" else "pdf"
                                        val dest = File(inputDir, "in_$index.$extension")
                                        tempFiles.add(dest)
                                        val stream = context.contentResolver.openInputStream(uri)
                                            ?: error("Cannot open input file")
                                        stream.use { input ->
                                            FileOutputStream(dest).use { output ->
                                                input.copyTo(output)
                                            }
                                        }
                                        dest
                                    }

                                    val outputDir = File(context.filesDir, "documents")
                                    outputDir.mkdirs()
                                    val rawName = queryDisplayName(context, uris.first())
                                    val base = if (rawName != null && rawName.isNotBlank()) {
                                        rawName
                                    } else {
                                        "document"
                                    }
                                    val suffix = when (toolKey) {
                                        "merge" -> "merged"
                                        "extract" -> "pages"
                                        "rotate" -> "rotated"
                                        "compress" -> "compressed"
                                        "numbers" -> "numbered"
                                        "watermark" -> "watermarked"
                                        else -> "images"
                                    }
                                    val outputFile = File(
                                        outputDir,
                                        PdfToolPlanner.outputFileName(base, suffix)
                                    )

                                    val operation: Result<Unit> = when (toolKey) {
                                        "merge" -> PdfToolEngine.merge(inputs, outputFile)
                                        "extract" -> {
                                            val pageCount = PdfToolEngine.pageCount(inputs.first())
                                            val pages = PdfToolPlanner.parsePageSelection(
                                                pagesInput,
                                                pageCount
                                            )
                                            if (pages == null) {
                                                return@withContext PdfToolOutcome(
                                                    message = "شماره صفحات معتبر نیست."
                                                )
                                            }
                                            PdfToolEngine.extractPages(
                                                inputs.first(),
                                                pages,
                                                outputFile
                                            )
                                        }
                                        "rotate" -> PdfToolEngine.rotate(
                                            inputs.first(),
                                            outputFile,
                                            rotateDegrees
                                        )
                                        "compress" -> PdfToolEngine.compress(
                                            inputs.first(),
                                            outputFile,
                                            scalePercent = compression
                                        )
                                        "numbers" -> PdfToolEngine.addPageNumbers(
                                            inputs.first(),
                                            outputFile,
                                            persianDigits = usePersianDigits
                                        )
                                        "watermark" -> PdfToolEngine.addTextWatermark(
                                            inputs.first(),
                                            outputFile,
                                            watermark
                                        )
                                        else -> PdfToolEngine.imagesToPdf(inputs, outputFile)
                                    }

                                    if (operation.isFailure) {
                                        val detail = operation.exceptionOrNull()?.message.orEmpty()
                                        PdfToolOutcome(message = "$PDF_ERROR_PREFIX$detail")
                                    } else {
                                        val sizeKb = (outputFile.length() / 1024).coerceAtLeast(1L)
                                        val record = ExportRecord(
                                            sessionId = "pdf-tools",
                                            sessionTitle = outputFile.name,
                                            fileName = outputFile.name,
                                            format = ExportFormat.PDF,
                                            filePath = outputFile.absolutePath,
                                            fileSizeFormatted = "$sizeKb KB"
                                        )
                                        val publish = DownloadsPublisher.publish(
                                            context,
                                            outputFile,
                                            outputFile.name,
                                            "application/pdf"
                                        )
                                        val downloadNote = if (publish is DownloadsPublisher.Outcome.Published) {
                                            "\nرونوشت در پوشهٔ Download ذخیره شد: ${publish.displayName}"
                                        } else {
                                            ""
                                        }
                                        PdfToolOutcome(
                                            record = record,
                                            message = "$PDF_DONE_PREFIX${outputFile.name}$downloadNote"
                                        )
                                    }
                                } catch (t: Throwable) {
                                    PdfToolOutcome(
                                        message = "$PDF_ERROR_PREFIX${t.message.orEmpty()}"
                                    )
                                } finally {
                                    tempFiles.forEach { file ->
                                        runCatching { file.delete() }
                                    }
                                }
                            }
                            resultRecord = outcome.record
                            message = outcome.message
                        } finally {
                            isWorking = false
                        }
                    }
                },
                enabled = !isWorking,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_run_btn")
            ) {
                Text("اجرا")
            }

            if (isWorking) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "در حال پردازش...",
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            message?.let { currentMessage ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentMessage,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            resultRecord?.let { record ->
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { FileShareHelper.shareFile(context, record) }) {
                        Text("اشتراک‌گذاری")
                    }
                    Button(onClick = { FileShareHelper.openFile(context, record) }) {
                        Text("باز کردن")
                    }
                }
            }
        }
    }
}
