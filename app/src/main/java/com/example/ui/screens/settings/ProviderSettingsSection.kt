package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.repository.ProviderKeyMetadata
import com.example.ui.components.AdaptiveLabel
import com.example.ui.viewmodel.ProviderUiState
import com.example.ui.viewmodel.ScanStatus

private const val BUILD_TIME_GEMINI_KEY_ID = "builtin:gemini"

/**
 * Multi-provider API key management card for Gemini, OpenAI, and Anthropic.
 * Never prefills or reveals stored secrets and never renders build-time keys as manageable rows.
 */
@Composable
fun ProviderSettingsSection(
    state: ProviderUiState,
    onAddKey: (ProviderId, String, String) -> Unit,
    onSetKeyEnabled: (String, Boolean) -> Unit,
    onSelectActiveProvider: (ProviderId?) -> Unit,
    onSelectKey: (ProviderId, String?) -> Unit,
    onDeleteKey: (String) -> Unit,
    onRescanKey: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedAddProvider by remember(state.activeProvider) {
        mutableStateOf(state.activeProvider ?: ProviderId.GEMINI)
    }
    var labelInput by remember { mutableStateOf("") }
    var secretInput by remember { mutableStateOf("") }
    var pendingDeleteKey by remember { mutableStateOf<ProviderKeyMetadata?>(null) }

    val manageableKeys = remember(state.keys) {
        state.keys.filter {
            it.origin != CredentialOrigin.BUILD_TIME && it.keyRecordId != BUILD_TIME_GEMINI_KEY_ID
        }
    }
    val scanRunning = state.scan?.status == ScanStatus.RUNNING

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("provider_keys_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "کلیدهای هوش مصنوعی (Gemini، OpenAI، Anthropic)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "کلیدها تنها روی همین دستگاه نگهداری می‌شوند؛ پس از ذخیره، متن کلید هرگز دوباره نمایش داده نمی‌شود.",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Active provider selector
            Text(
                text = "ارائه‌دهندهٔ فعال:",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProviderId.entries.forEach { provider ->
                    val isActive = state.activeProvider == provider
                    OutlinedButton(
                        onClick = {
                            selectedAddProvider = provider
                            onSelectActiveProvider(provider)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("active_provider_${provider.id}"),
                        shape = RoundedCornerShape(8.dp),
                        colors = if (isActive) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            ButtonDefaults.outlinedButtonColors()
                        },
                        border = BorderStroke(
                            if (isActive) 1.5.dp else 1.dp,
                            if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        AdaptiveLabel(
                            text = providerDisplayName(provider),
                            fontSize = 11.sp,
                            itemCount = 3,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Add key form
            Text(
                text = "افزودن کلید جدید برای ${providerDisplayName(selectedAddProvider)}:",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProviderId.entries.forEach { provider ->
                    val isTarget = selectedAddProvider == provider
                    OutlinedButton(
                        onClick = { selectedAddProvider = provider },
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .testTag("add_key_provider_${provider.id}"),
                        shape = RoundedCornerShape(8.dp),
                        colors = if (isTarget) {
                            ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.secondary
                            )
                        } else {
                            ButtonDefaults.outlinedButtonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        AdaptiveLabel(providerDisplayName(provider), fontSize = 10.sp, itemCount = 3)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = labelInput,
                onValueChange = { if (it.length <= 40) labelInput = it },
                label = { Text("برچسب کلید (۱ تا ۴۰ کاراکتر)") },
                placeholder = { Text("مثلاً: کلید شخصی") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("provider_key_label_input"),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = secretInput,
                onValueChange = { secretInput = it },
                label = { Text("کلید API") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("provider_key_secret_input"),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            val canAdd = labelInput.trim().length in 1..40 && secretInput.trim().isNotEmpty()
            Button(
                onClick = {
                    val trimmedLabel = labelInput.trim().take(40)
                    val trimmedSecret = secretInput.trim()
                    if (trimmedLabel.isNotEmpty() && trimmedSecret.isNotEmpty()) {
                        onAddKey(selectedAddProvider, trimmedLabel, trimmedSecret)
                        labelInput = ""
                        secretInput = ""
                    }
                },
                enabled = canAdd,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("add_provider_key_button"),
                shape = RoundedCornerShape(8.dp)
            ) {
                AdaptiveLabel("افزودن و اسکن کلید")
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Provider sections for Gemini, OpenAI, and Anthropic
            ProviderId.entries.forEach { provider ->
                val providerKeys = manageableKeys.filter { it.providerId == provider }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = providerDisplayName(provider),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (providerKeys.isEmpty()) {
                    Text(
                        text = "کلیدی برای ${providerDisplayName(provider)} ثبت نشده است.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    )
                } else {
                    val selectedForProvider = state.selections[provider]
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        providerKeys.forEach { keyMeta ->
                            val isSelected = selectedForProvider == keyMeta.keyRecordId ||
                                (selectedForProvider == null && state.activeKey?.keyRecordId == keyMeta.keyRecordId)
                            ProviderKeyRow(
                                keyMeta = keyMeta,
                                isSelected = isSelected,
                                scanRunning = scanRunning,
                                onToggleEnabled = { enabled -> onSetKeyEnabled(keyMeta.keyRecordId, enabled) },
                                onSelectActive = { onSelectKey(provider, keyMeta.keyRecordId) },
                                onRescan = { onRescanKey(keyMeta.keyRecordId) },
                                onRequestDelete = { pendingDeleteKey = keyMeta }
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDeleteKey?.let { keyToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteKey = null },
            title = { Text("حذف کلید «${keyToDelete.label}»", fontWeight = FontWeight.Bold) },
            text = {
                Text("حذف این کلید تنها نسخهٔ محلیِ آن را از این دستگاه پاک می‌کند و قابل بازیابی نیست. ادامه می‌دهید؟")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteKey = null
                        onDeleteKey(keyToDelete.keyRecordId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    AdaptiveLabel("حذف کلید", itemCount = 2)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeleteKey = null }) {
                    AdaptiveLabel("انصراف", itemCount = 2)
                }
            }
        )
    }
}

@Composable
private fun ProviderKeyRow(
    keyMeta: ProviderKeyMetadata,
    isSelected: Boolean,
    scanRunning: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectActive: () -> Unit,
    onRescan: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = onSelectActive,
                    modifier = Modifier.testTag("provider_key_active_${keyMeta.keyRecordId}")
                )
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = keyMeta.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.testTag("provider_key_label_${keyMeta.keyRecordId}")
                    )
                    Text(
                        text = if (keyMeta.enabled) "فعال" else "غیرفعال",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.5.sp
                        )
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = keyMeta.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("provider_key_enabled_${keyMeta.keyRecordId}")
                )
                IconButton(
                    onClick = onRescan,
                    enabled = !scanRunning,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("scan_models_${keyMeta.keyRecordId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "اسکن مدل‌ها",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("provider_key_delete_${keyMeta.keyRecordId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "حذف کلید",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

internal fun providerDisplayName(providerId: ProviderId): String = when (providerId) {
    ProviderId.GEMINI -> "Gemini"
    ProviderId.OPENAI -> "OpenAI"
    ProviderId.ANTHROPIC -> "Anthropic"
}
