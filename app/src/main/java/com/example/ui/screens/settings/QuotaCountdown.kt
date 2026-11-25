package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.QuotaReset
import com.example.data.remote.provider.SystemClock
import com.example.domain.bidi.BidiEngine
import com.example.domain.provider.QuotaCountdownFormatter
import com.example.ui.viewmodel.QuotaUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Displays key-wide quota status and a live 1-second ticking countdown while visible,
 * or the exact unknown-reset sentence when the provider did not supply a reset time.
 */
@Composable
fun QuotaCountdown(
    quota: QuotaUiState?,
    usePersianDigits: Boolean = true,
    clock: Clock = SystemClock,
    formatter: QuotaCountdownFormatter = remember(clock) { QuotaCountdownFormatter(clock) },
    modifier: Modifier = Modifier
) {
    if (quota == null) return

    val hasKnownReset = !quota.unknownReset && (quota.resetAtEpochMs != null || quota.retryAfterMs != null)
    val effectiveReset = remember(quota.keyRecordId, quota.resetAtEpochMs, quota.retryAfterMs, quota.resetKind, quota.source, quota.scope) {
        if (!hasKnownReset) {
            null
        } else {
            val targetEpochMs = quota.resetAtEpochMs ?: quota.retryAfterMs?.let { clock.nowEpochMs() + it }
            QuotaReset(
                kind = quota.resetKind,
                resetAtEpochMs = targetEpochMs,
                retryAfterMs = null,
                source = quota.source,
                scope = quota.scope
            )
        }
    }

    var formattedCountdown by remember(quota.keyRecordId, effectiveReset, usePersianDigits) {
        mutableStateOf(
            if (effectiveReset == null) {
                QuotaCountdownFormatter.UNKNOWN_RESET_MESSAGE
            } else {
                applyDigitPreference(formatter.format(effectiveReset), usePersianDigits)
            }
        )
    }

    if (effectiveReset != null) {
        LaunchedEffect(quota.keyRecordId, effectiveReset, usePersianDigits) {
            while (isActive) {
                formattedCountdown = applyDigitPreference(formatter.format(effectiveReset), usePersianDigits)
                delay(1_000L)
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quota_countdown_card"),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF451A03).copy(alpha = 0.4f)),
        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "سهمیهٔ کلید به پایان رسیده است (${quota.providerId.id})",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFCD34D)
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formattedCountdown,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier.testTag("quota_reset_text")
            )
            if (quota.source.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "منبع: ${quota.source}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

private fun applyDigitPreference(value: String, usePersianDigits: Boolean): String {
    if (usePersianDigits) return BidiEngine.toPersianDigits(value)
    val sb = StringBuilder(value.length)
    for (ch in value) {
        if (ch in '۰'..'۹') {
            sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
        } else {
            sb.append(ch)
        }
    }
    return sb.toString()
}
