package com.example.domain.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.domain.bidi.BidiEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * On-device PDF operations built on PdfRenderer (reading) and PdfDocument (writing).
 * Every operation fails fast on invalid arguments and never leaves a partial output file behind.
 */
internal object PdfToolEngine {

    private const val RENDER_SCALE = 2f
    private const val A4_WIDTH = 595
    private const val A4_HEIGHT = 842
    private const val MAX_IMAGE_PIXELS = 4_000_000L

    private fun renderPage(page: PdfRenderer.Page, scale: Float = RENDER_SCALE): Bitmap {
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    private fun <T> withInput(file: File, block: (PdfRenderer) -> T): T {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(pfd)
            try {
                return block(renderer)
            } finally {
                renderer.close()
            }
        } finally {
            pfd.close()
        }
    }

    private fun writeDocument(output: File, block: (PdfDocument) -> Unit) {
        output.parentFile?.mkdirs()
        val doc = PdfDocument()
        var opened = false
        try {
            block(doc)
            opened = true
            FileOutputStream(output).use { stream ->
                doc.writeTo(stream)
            }
        } catch (t: Throwable) {
            if (opened) {
                runCatching { if (output.exists()) output.delete() }
            }
            throw t
        } finally {
            runCatching { doc.close() }
        }
    }

    fun pageCount(file: File): Int =
        runCatching { withInput(file) { it.pageCount } }.getOrDefault(-1)

    fun merge(inputs: List<File>, output: File): Result<Unit> = runCatching {
        require(inputs.isNotEmpty()) { "No input files" }
        writeDocument(output) { doc ->
            var outputPageNumber = 1
            for (input in inputs) {
                withInput(input) { renderer ->
                    for (index in 0 until renderer.pageCount) {
                        val page = renderer.openPage(index)
                        try {
                            val bitmap = renderPage(page)
                            val width = page.width
                            val height = page.height
                            val pageInfo = PdfDocument.PageInfo.Builder(
                                width,
                                height,
                                outputPageNumber
                            ).create()
                            val outPage = doc.startPage(pageInfo)
                            outPage.canvas.drawBitmap(
                                bitmap,
                                null,
                                RectF(0f, 0f, width.toFloat(), height.toFloat()),
                                null
                            )
                            doc.finishPage(outPage)
                            bitmap.recycle()
                            outputPageNumber++
                        } finally {
                            page.close()
                        }
                    }
                }
            }
        }
        Unit
    }

    fun extractPages(input: File, pages: List<Int>, output: File): Result<Unit> = runCatching {
        require(pages.isNotEmpty()) { "No pages selected" }
        writeDocument(output) { doc ->
            withInput(input) { renderer ->
                var outputIndex = 0
                for (index in pages) {
                    require(index in 1..renderer.pageCount) { "Page out of range: $index" }
                    val page = renderer.openPage(index - 1)
                    try {
                        val bitmap = renderPage(page)
                        val width = page.width
                        val height = page.height
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            width,
                            height,
                            outputIndex + 1
                        ).create()
                        val outPage = doc.startPage(pageInfo)
                        outPage.canvas.drawBitmap(
                            bitmap,
                            null,
                            RectF(0f, 0f, width.toFloat(), height.toFloat()),
                            null
                        )
                        doc.finishPage(outPage)
                        bitmap.recycle()
                        outputIndex++
                    } finally {
                        page.close()
                    }
                }
            }
        }
        Unit
    }

    fun rotate(input: File, output: File, degrees: Int): Result<Unit> = runCatching {
        require(degrees == 90 || degrees == 180 || degrees == 270) {
            "Unsupported rotation: $degrees"
        }
        writeDocument(output) { doc ->
            withInput(input) { renderer ->
                for (index in 0 until renderer.pageCount) {
                    val page = renderer.openPage(index)
                    try {
                        val src = renderPage(page)
                        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
                        val rotated = Bitmap.createBitmap(
                            src,
                            0,
                            0,
                            src.width,
                            src.height,
                            matrix,
                            true
                        )
                        val width = page.width
                        val height = page.height
                        val outWidth = if (degrees == 180) width else height
                        val outHeight = if (degrees == 180) height else width
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            outWidth,
                            outHeight,
                            index + 1
                        ).create()
                        val outPage = doc.startPage(pageInfo)
                        outPage.canvas.drawBitmap(
                            rotated,
                            null,
                            RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat()),
                            null
                        )
                        doc.finishPage(outPage)
                        if (rotated !== src) rotated.recycle()
                        src.recycle()
                    } finally {
                        page.close()
                    }
                }
            }
        }
        Unit
    }

    fun compress(
        input: File,
        output: File,
        scalePercent: Int = 70,
        jpegQuality: Int = 60
    ): Result<Unit> = runCatching {
        val safeScale = scalePercent.coerceIn(30, 100)
        val safeQuality = jpegQuality.coerceIn(10, 100)
        writeDocument(output) { doc ->
            withInput(input) { renderer ->
                for (index in 0 until renderer.pageCount) {
                    val page = renderer.openPage(index)
                    try {
                        val scale = RENDER_SCALE * safeScale / 100f
                        val rendered = renderPage(page, scale)
                        val jpegOut = ByteArrayOutputStream()
                        rendered.compress(Bitmap.CompressFormat.JPEG, safeQuality, jpegOut)
                        val bytes = jpegOut.toByteArray()
                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        val drawn = decoded ?: rendered
                        val width = page.width
                        val height = page.height
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            width,
                            height,
                            index + 1
                        ).create()
                        val outPage = doc.startPage(pageInfo)
                        outPage.canvas.drawBitmap(
                            drawn,
                            null,
                            RectF(0f, 0f, width.toFloat(), height.toFloat()),
                            null
                        )
                        doc.finishPage(outPage)
                        if (decoded != null) decoded.recycle()
                        rendered.recycle()
                    } finally {
                        page.close()
                    }
                }
            }
        }
        Unit
    }

    fun addPageNumbers(
        input: File,
        output: File,
        persianDigits: Boolean = false
    ): Result<Unit> = runCatching {
        writeDocument(output) { doc ->
            withInput(input) { renderer ->
                val total = renderer.pageCount
                for (index in 0 until total) {
                    val page = renderer.openPage(index)
                    try {
                        val bitmap = renderPage(page)
                        val width = page.width
                        val height = page.height
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            width,
                            height,
                            index + 1
                        ).create()
                        val outPage = doc.startPage(pageInfo)
                        val canvas = outPage.canvas
                        canvas.drawBitmap(
                            bitmap,
                            null,
                            RectF(0f, 0f, width.toFloat(), height.toFloat()),
                            null
                        )
                        val current = index + 1
                        val currentLabel = if (persianDigits) {
                            BidiEngine.toPersianDigits(current.toString())
                        } else {
                            current.toString()
                        }
                        val totalLabel = if (persianDigits) {
                            BidiEngine.toPersianDigits(total.toString())
                        } else {
                            total.toString()
                        }
                        val paint = Paint().apply {
                            color = Color.DKGRAY
                            textAlign = Paint.Align.CENTER
                            textSize = 12f
                        }
                        canvas.drawText(
                            "$currentLabel / $totalLabel",
                            width / 2f,
                            height - 24f,
                            paint
                        )
                        doc.finishPage(outPage)
                        bitmap.recycle()
                    } finally {
                        page.close()
                    }
                }
            }
        }
        Unit
    }

    fun addTextWatermark(input: File, output: File, text: String): Result<Unit> = runCatching {
        require(text.isNotBlank()) { "Watermark text is blank" }
        writeDocument(output) { doc ->
            withInput(input) { renderer ->
                for (index in 0 until renderer.pageCount) {
                    val page = renderer.openPage(index)
                    try {
                        val bitmap = renderPage(page)
                        val width = page.width
                        val height = page.height
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            width,
                            height,
                            index + 1
                        ).create()
                        val outPage = doc.startPage(pageInfo)
                        val canvas = outPage.canvas
                        canvas.drawBitmap(
                            bitmap,
                            null,
                            RectF(0f, 0f, width.toFloat(), height.toFloat()),
                            null
                        )
                        val paint = Paint().apply {
                            color = Color.GRAY
                            alpha = 70
                            textAlign = Paint.Align.CENTER
                            textSize = minOf(width, height) / 6f
                        }
                        canvas.save()
                        canvas.rotate(-30f, width / 2f, height / 2f)
                        canvas.drawText(text, width / 2f, height / 2f, paint)
                        canvas.restore()
                        doc.finishPage(outPage)
                        bitmap.recycle()
                    } finally {
                        page.close()
                    }
                }
            }
        }
        Unit
    }

    fun imagesToPdf(images: List<File>, output: File): Result<Unit> = runCatching {
        require(images.isNotEmpty()) { "No images provided" }
        writeDocument(output) { doc ->
            var decodedCount = 0
            for (image in images) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(image.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue

                val fitScale = minOf(
                    A4_WIDTH.toFloat() / bounds.outWidth,
                    A4_HEIGHT.toFloat() / bounds.outHeight
                )
                val scale = if (fitScale < 1f) fitScale else 1f
                val targetWidth = (bounds.outWidth * scale).toInt().coerceAtLeast(1)
                val targetHeight = (bounds.outHeight * scale).toInt().coerceAtLeast(1)

                var sampleSize = 1
                while ((targetWidth / sampleSize).toLong() *
                    (targetHeight / sampleSize).toLong() > MAX_IMAGE_PIXELS
                ) {
                    sampleSize *= 2
                }

                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bitmap = BitmapFactory.decodeFile(image.absolutePath, options) ?: continue
                decodedCount++
                val left = (A4_WIDTH - targetWidth) / 2f
                val top = (A4_HEIGHT - targetHeight) / 2f
                val dest = RectF(
                    left,
                    top,
                    left + targetWidth.toFloat(),
                    top + targetHeight.toFloat()
                )
                val pageInfo = PdfDocument.PageInfo.Builder(
                    A4_WIDTH,
                    A4_HEIGHT,
                    decodedCount
                ).create()
                val outPage = doc.startPage(pageInfo)
                outPage.canvas.drawBitmap(bitmap, null, dest, null)
                doc.finishPage(outPage)
                bitmap.recycle()
            }
            require(decodedCount > 0) { "No decodable images" }
        }
        Unit
    }
}
