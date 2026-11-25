package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ProviderModelEntity
import com.example.data.remote.provider.PricingClass
import com.example.domain.bidi.BidiEngine
import com.example.ui.components.AdaptiveLabel
import com.example.ui.viewmodel.ScanStatus
import com.example.ui.viewmodel.ScanUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays model scan progress, cancellation, first-success highlight, paid-probe confirmation
 * dialog with configurable cap (1..20, default 5), and complete ranked model results with
 * pricing provenance and exclusion/failure reasons.
 */
@Composable
fun ModelScanSection(
    scan: ScanUiState?,
    models: List<ProviderModelEntity>,
    usePersianDigits: Boolean = true,
    onConfirmPaidProbes: (Int) -> Unit,
    onCancelScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun shown(value: String): String =
        if (usePersianDigits) BidiEngine.toPersianDigits(value) else value

    if (scan == null && models.isEmpty()) return

    var capText by remember(scan?.keyRecordId, scan?.paidAuthorizationPromptRequired) {
        mutableStateOf("5")
    }

    if (scan != null && (scan.paidAuthorizationPromptRequired || scan.status == ScanStatus.AWAITING_PAID_AUTH)) {
        val paidCount = scan.paidCandidateModels.size
        val parsedCap = capText.trim().toIntOrNull()?.coerceIn(1, 20) ?: 5
        AlertDialog(
            onDismissRequest = onCancelScan,
            title = { Text("تأیید بررسی مدل‌های پولی", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = "تعداد مدل‌های پولی یا با تعرفهٔ نامشخص: ${shown(paidCount.toString())}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "پیش از ارسال هر درخواست پولی، سقف تعداد مدل برای بررسی (۱ تا ۲۰) را تأیید کنید.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = capText,
                        onValueChange = { input ->
                            val filtered = input.filter { it.isDigit() }.take(2)
                            capText = filtered
                        },
                        label = { Text("سقف اسکن (۱ تا ۲۰)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paid_probe_cap")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmPaidProbes(parsedCap) },
                    modifier = Modifier.testTag("paid_probe_confirm")
                ) {
                    AdaptiveLabel("تأیید و ادامه (${shown(parsedCap.toString())})", itemCount = 2)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = onCancelScan,
                    modifier = Modifier.testTag("scan_cancel")
                ) {
                    AdaptiveLabel("انصراف", itemCount = 2)
                }
            }
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("model_scan_section"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "نتایج اسکن و رتبه‌بندی مدل‌ها",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )

            if (scan != null) {
                Spacer(modifier = Modifier.height(8.dp))
                if (scan.status == ScanStatus.RUNNING) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_progress")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "در حال اسکن... کشف‌شده: ${shown(scan.discoveredCount.toString())} • بررسی‌شده: ${shown(scan.probedCount.toString())} • قابل‌استفاده: ${shown(scan.usableCount.toString())}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onCancelScan,
                                modifier = Modifier.testTag("scan_cancel"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                AdaptiveLabel("لغو", fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                } else {
                    Text(
                        text = scanStatusLabelFa(scan.status),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = when (scan.status) {
                                ScanStatus.COMPLETED -> Color(0xFF10B981)
                                ScanStatus.FAILED -> MaterialTheme.colorScheme.error
                                ScanStatus.CANCELLED -> Color(0xFFF59E0B)
                                else -> MaterialTheme.colorScheme.primary
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }

                if (!scan.firstUsableModelId.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {}
                            .testTag("scan_first_success"),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF064E3B).copy(alpha = 0.5f)),
                        border = BorderStroke(1.dp, Color(0xFF10B981))
                    ) {
                        Text(
                            text = "نخستین مدل آمادهٔ پاسخ‌گویی: ${scan.firstUsableModelId}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color(0xFFA7F3D0),
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (!scan.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = scan.errorMessage,
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.error)
                    )
                }
            }

            if (models.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                val sortedModels = remember(models) {
                    models.sortedWith(
                        compareByDescending<ProviderModelEntity> { it.usable }
                            .thenBy { it.rank ?: Int.MAX_VALUE }
                            .thenBy { it.modelId }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sortedModels.forEach { model ->
                        ModelResultRow(
                            model = model,
                            shown = ::shown
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelResultRow(
    model: ProviderModelEntity,
    shown: (String) -> String
) {
    val pricingClass = remember(model.pricingClass) {
        runCatching { PricingClass.valueOf(model.pricingClass) }.getOrDefault(PricingClass.UNKNOWN)
    }
    val pricingLabel = when (pricingClass) {
        PricingClass.FREE_ELIGIBLE -> "رایگان / واجد شرایط رایگان"
        PricingClass.PAID -> "پولی"
        PricingClass.UNKNOWN -> "تعرفه نامشخص"
    }
    val checkedDate = remember(model.pricingCheckedAt) {
        model.pricingCheckedAt?.let { epoch ->
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epoch))
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("scan_result_${model.modelId}"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (model.usable) Color(0xFF10B981).copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        if (model.rank != null) {
                            append("#${shown(model.rank.toString())} ")
                        }
                        append(model.displayName?.takeIf { it.isNotBlank() } ?: model.modelId)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (model.usable) {
                        val latency = model.rankLatencyMs?.let { " (${shown(it.toString())}ms)" }.orEmpty()
                        "قابل استفاده$latency"
                    } else {
                        "غیرقابل استفاده"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (model.usable) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
            if (!model.displayName.isNullOrBlank() && model.displayName != model.modelId) {
                Text(
                    text = model.modelId,
                    style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            val pricingMeta = buildString {
                append("تعرفه: $pricingLabel")
                if (!model.pricingSource.isNullOrBlank()) {
                    append(" • منبع: ${model.pricingSource}")
                }
                if (!checkedDate.isNullOrBlank()) {
                    append(" • تاریخ: ${shown(checkedDate)}")
                }
            }
            Text(
                text = pricingMeta,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            if (!model.exclusionReason.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "دلیل: ${model.exclusionReason}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                )
            }
        }
    }
}

private fun scanStatusLabelFa(status: ScanStatus): String = when (status) {
    ScanStatus.RUNNING -> "در حال اسکن..."
    ScanStatus.AWAITING_PAID_AUTH -> "در انتظار تأیید بررسی مدل‌های پولی"
    ScanStatus.PAUSED -> "اسکن متوقف شد"
    ScanStatus.COMPLETED -> "اسکن کامل شد"
    ScanStatus.FAILED -> "اسکن با خطا متوقف شد"
    ScanStatus.CANCELLED -> "اسکن لغو شد"
}
