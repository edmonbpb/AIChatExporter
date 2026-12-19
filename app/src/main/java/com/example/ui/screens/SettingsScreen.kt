package com.example.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.config.CloudFeatures
import com.example.domain.bidi.BidiEngine
import com.example.ui.components.AdaptiveLabel
import com.example.data.remote.drive.DriveAuth
import com.example.ui.screens.settings.ModelScanSection
import com.example.ui.screens.settings.ProviderSettingsSection
import com.example.ui.screens.settings.QuotaCountdown
import com.example.ui.theme.AppearanceDefaults
import com.example.ui.theme.AppFontFamilyPreset
import com.example.ui.theme.AppTextColorPreset
import com.example.ui.theme.AppThemePreset
import com.example.ui.theme.Cyan40
import com.example.ui.theme.Indigo40
import com.example.ui.theme.appBaseTextColor
import com.example.ui.theme.effectiveFontFamily
import com.example.ui.theme.effectiveTextScale
import com.example.ui.viewmodel.MainViewModel
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    accountEnabled: Boolean = CloudFeatures.ACCOUNT_ENABLED,
    driveEnabled: Boolean = CloudFeatures.DRIVE_BACKUP_ENABLED
) {
    val userProfile by viewModel.userProfile.collectAsState()
    val usePersianDigits by viewModel.usePersianDigits.collectAsState()
    val currentThemePreset by viewModel.currentThemePreset.collectAsState()
    val fontScale by viewModel.fontScale.collectAsState()
    val fontFamilyPreset by viewModel.fontFamilyPreset.collectAsState()
    val textColorPreset by viewModel.textColorPreset.collectAsState()
    val globalTextScaleCustomized by viewModel.globalTextScaleCustomized.collectAsState()
    val globalFontFamilyCustomized by viewModel.globalFontFamilyCustomized.collectAsState()
    val navTextScale by viewModel.navTextScale.collectAsState()
    val navFontFamilyPreset by viewModel.navFontFamilyPreset.collectAsState()
    val breadcrumbTextScale by viewModel.breadcrumbTextScale.collectAsState()
    val breadcrumbFontFamilyPreset by viewModel.breadcrumbFontFamilyPreset.collectAsState()
    val appLockEnabled by viewModel.appLockEnabled.collectAsState()
    val providerState by viewModel.providerState.collectAsState()
    val driveStatus by viewModel.driveBackupStatus.collectAsState()
    val driveLinked by viewModel.driveLinked.collectAsState()
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showResetAppearanceDialog by remember { mutableStateOf(false) }

    // What the navigation components really draw right now: a global feature the user customised
    // wins over the component's own saved value; an untouched global default lets it through.
    val effectiveNavScale = effectiveTextScale(fontScale, globalTextScaleCustomized, navTextScale)
    val effectiveNavFamily = effectiveFontFamily(fontFamilyPreset, globalFontFamilyCustomized, navFontFamilyPreset)
    val effectiveBreadcrumbScale = effectiveTextScale(fontScale, globalTextScaleCustomized, breadcrumbTextScale)
    val effectiveBreadcrumbFamily =
        effectiveFontFamily(fontFamilyPreset, globalFontFamilyCustomized, breadcrumbFontFamilyPreset)

    // The lock switch only makes sense when this phone already has a pattern, PIN or password.
    val securityContext = LocalContext.current
    val deviceCredentialAvailable = remember(securityContext) {
        securityContext.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    }

    var readerKeyInput by rememberSaveable(key = "reader_key_input") { mutableStateOf(viewModel.getReaderApiKey()) }
    val scrollState = rememberScrollState()

    // One-way backup into a visible folder. The permission is asked here, never silently.
    val driveContext = LocalContext.current
    LaunchedEffect(viewModel, driveEnabled) { if (driveEnabled) viewModel.refreshDriveConnection() }
    val driveSignInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_CANCELED) {
            viewModel.onDriveConsentResult(false)
        } else if (result.resultCode != Activity.RESULT_OK) {
            viewModel.onDriveConsentError()
        } else {
            try {
                val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                    .getResult(ApiException::class.java)
                if (account != null) viewModel.onDriveConsentResult(true)
                else viewModel.onDriveConsentError()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                viewModel.onDriveConsentError()
            }
        }
    }
    val driveRecoveryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        when (result.resultCode) {
            Activity.RESULT_OK -> viewModel.onDriveConsentResult(true)
            Activity.RESULT_CANCELED -> viewModel.onDriveConsentResult(false)
            else -> viewModel.onDriveConsentError()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp)
            .testTag("settings_screen")
    ) {
        // Banner Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF1E1B4B), Color(0xFF0F172A))
                    )
                )
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            brush = Brush.linearGradient(listOf(Indigo40, Cyan40)),
                            shape = RoundedCornerShape(10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "تنظیمات سامانه و ظاهر",
                        style = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "پوسته‌ها، اندازه فونت، هوش مصنوعی و پشتیبان‌گیری",
                        style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF94A3B8), fontSize = 11.5.sp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // User Account Profile Card
        if (accountEnabled) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("user_profile_card"),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Indigo40),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (userProfile?.isGuest == true) "👤" else "👑",
                                fontSize = 18.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = userProfile?.name ?: "کاربر سامانه",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${userProfile?.email ?: ""} • ${userProfile?.role ?: ""}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }

                    if (accountAction(userProfile?.isGuest == true) == AccountAction.SIGN_IN_WITH_GOOGLE) {
                        val context = LocalContext.current
                        OutlinedButton(
                            onClick = {
                                viewModel.loginWithGoogle(
                                    context,
                                    onSuccess = {},
                                    onError = { message -> viewModel.showMessage(message) }
                                )
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("sign_in_google_btn")
                        ) {
                            AdaptiveLabel("ورود با گوگل", fontSize = 12.sp)
                        }
                    } else {
                        // Disconnecting Google Drive keeps the account and the conversations on this device.
                        OutlinedButton(
                            onClick = { showDisconnectDialog = true },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("disconnect_btn"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "قطع اتصال",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (driveEnabled) {
                Spacer(modifier = Modifier.height(10.dp))

                if (!driveLinked) {
                    OutlinedButton(
                        onClick = {
                            if (viewModel.beginDriveConsent()) {
                                try {
                                    val recoveryIntent = viewModel.pendingDriveRecoveryIntent
                                    if (recoveryIntent != null) driveRecoveryLauncher.launch(recoveryIntent)
                                    else driveSignInLauncher.launch(DriveAuth.client(driveContext).signInIntent)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    viewModel.onDriveConsentError()
                                }
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("drive_connect_btn")
                    ) {
                        AdaptiveLabel("اتصال به گوگل درایو", fontSize = 13.sp)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "برای پشتیبان‌گیری، یک بار اجازهٔ دسترسی به فایل‌های همین برنامه در درایو لازم است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.backUpToDriveNow() },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("drive_backup_now")
                        ) {
                            AdaptiveLabel("پشتیبان‌گیری همین حالا", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { viewModel.restoreFromDrive() },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("drive_restore")
                        ) {
                            AdaptiveLabel("بازگردانی", fontSize = 13.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "هر روزی که برنامه را باز کنی، حداکثر یک پشتیبان خودکار در پوشهٔ AIChatExporter/ ساخته می‌شود. " +
                            "بازگردانی هیچ گفتگویی را پاک نمی‌کند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = driveStatus ?: ("آخرین پشتیبان: " + (viewModel.driveLastBackupDate()?.let { if (usePersianDigits) BidiEngine.toPersianDigits(it) else it } ?: "هنوز نه")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("drive_status")
                )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        }

        if (!driveEnabled) {
            // Local backup card (on-device only)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_backup_card"),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "پشتیبان‌گیری محلی",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.backUpToDriveNow() },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("local_backup_now")
                        ) {
                            AdaptiveLabel("پشتیبان‌گیری همین حالا", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { viewModel.restoreFromDrive() },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("local_restore")
                        ) {
                            AdaptiveLabel("بازگردانی", fontSize = 13.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "هر روزی که برنامه را باز کنی، حداکثر یک پشتیبان خودکار ساخته می‌شود. بازگردانی هیچ گفتگویی را پاک نمی‌کند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "پشتیبان‌ها فقط در حافظهٔ داخلیِ خودِ برنامه روی همین گوشی ذخیره می‌شوند؛ به هیچ سروری فرستاده نمی‌شوند و با حذف برنامه پاک می‌شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = driveStatus ?: ("آخرین پشتیبان: " + (viewModel.driveLastBackupDate()?.let { if (usePersianDigits) BidiEngine.toPersianDigits(it) else it } ?: "هنوز نه")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("local_backup_status")
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // 🌟 Theme Selector Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ColorLens, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("پوسته و تم رنگی برنامه", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemePreset.values().forEach { preset ->
                        val isSelected = currentThemePreset == preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color(0xFF0F172A).copy(alpha = 0.4f))
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF334155),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { viewModel.setThemePreset(preset) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 3 Color Swatch Dots
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(preset.previewPrimary))
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(preset.previewSecondary))
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(preset.previewBg).border(0.5.dp, Color.Gray, CircleShape))
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = preset.titleFa,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                )
                            }
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = "انتخاب‌شده", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 🌟 Typography & Font Size Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FormatSize, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("اندازه فونت و قلم نوشته‌ها", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
                Spacer(modifier = Modifier.height(10.dp))

                // Font Scale Chips
                Text("مقیاس اندازه متن:", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val scales = listOf(
                        0.85f to "۸۵٪ (ریز)",
                        1.00f to "۱۰۰٪ (عادی)",
                        1.15f to "۱۱۵٪ (بزرگ)",
                        1.30f to "۱۳۰٪ (خیلی بزرگ)"
                    )
                    scales.forEach { (scale, label) ->
                        val isSelected = kotlin.math.abs(fontScale - scale) < 0.05f
                        OutlinedButton(
                            onClick = { viewModel.setFontScale(scale) },
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("global_scale_${(scale * 100).roundToInt()}"),
                            shape = RoundedCornerShape(8.dp),
                            colors = if (isSelected) ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.primary
                            ) else ButtonDefaults.outlinedButtonColors(),
                            border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF334155)),
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            AdaptiveLabel(label, fontSize = 10.sp, itemCount = 4, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Font Family Selector
                Text("نوع قلم (فونت):", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppFontFamilyPreset.values().forEach { fontPreset ->
                        val isSelected = fontFamilyPreset == fontPreset
                        OutlinedButton(
                            onClick = { viewModel.setFontFamilyPreset(fontPreset) },
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("global_family_${fontPreset.id}"),
                            shape = RoundedCornerShape(8.dp),
                            colors = if (isSelected) ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.secondary
                            ) else ButtonDefaults.outlinedButtonColors(),
                            border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.secondary else Color(0xFF334155)),
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            AdaptiveLabel(fontPreset.titleFa, fontSize = 10.sp, itemCount = 4, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Live Preview Box — follows the current theme surface and the chosen base colour,
                // so what the user reads here is what the pages will draw.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "پیش‌نمایش: متن مکالمات هوش مصنوعی با این فونت و مقیاس اندازه نمایش داده می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = appBaseTextColor(),
                        modifier = Modifier.testTag("appearance_preview")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 🎨 Base text colour palette (closed list, readable on both dark and light themes)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("رنگ پایهٔ متن‌های رابط و گفتگو", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "فقط رنگ متن عادی را تغییر می‌دهد؛ رنگ خطا، هشدار، موفقیت، پیوند، انتخاب و متن کد دست‌نخورده می‌مانند.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextColorPreset.values().toList().chunked(4).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowPresets.forEach { preset ->
                                val isSelected = textColorPreset == preset
                                OutlinedButton(
                                    onClick = { viewModel.setTextColorPreset(preset) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("text_color_${preset.id}"),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = if (isSelected) ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        contentColor = MaterialTheme.colorScheme.primary
                                    ) else ButtonDefaults.outlinedButtonColors(),
                                    border = BorderStroke(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF334155)
                                    ),
                                    contentPadding = PaddingValues(horizontal = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(preset.swatch(currentThemePreset.isDark))
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    AdaptiveLabel(
                                        text = preset.titleFa,
                                        fontSize = 9.5.sp,
                                        itemCount = rowPresets.size,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            // Keep the last row's chips the same width as the full rows above.
                            repeat(4 - rowPresets.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 🧭 Local text settings of the two navigation components
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Navigation, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("متن نوار ناوبری و مسیرنما", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "اندازهٔ هندسی نوار و آیکون‌ها مستقل است؛ این تنظیم‌ها فقط نوشته‌ها را تغییر می‌دهند.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(modifier = Modifier.height(12.dp))

                LocalTextSettingsSection(
                    title = "نوار ناوبری پایین",
                    scale = navTextScale,
                    family = navFontFamilyPreset,
                    effectiveScale = effectiveNavScale,
                    effectiveFamily = effectiveNavFamily,
                    scaleTagPrefix = "nav_local_scale",
                    familyTagPrefix = "nav_local_family",
                    effectiveTag = "nav_effective_summary",
                    onScaleSelected = { viewModel.setNavTextScale(it) },
                    onFamilySelected = { viewModel.setNavFontFamilyPreset(it) }
                )

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(10.dp))

                LocalTextSettingsSection(
                    title = "مسیرنما (Breadcrumb)",
                    scale = breadcrumbTextScale,
                    family = breadcrumbFontFamilyPreset,
                    effectiveScale = effectiveBreadcrumbScale,
                    effectiveFamily = effectiveBreadcrumbFamily,
                    scaleTagPrefix = "breadcrumb_local_scale",
                    familyTagPrefix = "breadcrumb_local_family",
                    effectiveTag = "breadcrumb_effective_summary",
                    onScaleSelected = { viewModel.setBreadcrumbTextScale(it) },
                    onFamilySelected = { viewModel.setBreadcrumbFontFamilyPreset(it) }
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ♻️ Reset every appearance setting back to the Obsidian defaults
        OutlinedButton(
            onClick = { showResetAppearanceDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .testTag("reset_appearance_btn"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
        ) {
            AdaptiveLabel("بازنشانی تنظیمات ظاهر", fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Multi-Provider Key, Quota & Model Scan Sections
        ProviderSettingsSection(
            state = providerState,
            onAddKey = { providerId, label, secret ->
                viewModel.addProviderKey(providerId, label, secret)
            },
            onSetKeyEnabled = { keyRecordId, enabled ->
                viewModel.setProviderKeyEnabled(keyRecordId, enabled)
            },
            onSelectActiveProvider = { providerId ->
                viewModel.selectActiveProvider(providerId)
            },
            onSelectKey = { providerId, keyRecordId ->
                viewModel.selectProviderKey(providerId, keyRecordId)
            },
            onDeleteKey = { keyRecordId ->
                viewModel.deleteProviderKey(keyRecordId)
            },
            onRescanKey = { keyRecordId ->
                viewModel.rescanProviderKey(keyRecordId)
            }
        )

        if (providerState.quota != null) {
            Spacer(modifier = Modifier.height(10.dp))
            QuotaCountdown(
                quota = providerState.quota,
                usePersianDigits = usePersianDigits
            )
        }

        if (providerState.scan != null || providerState.models.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            ModelScanSection(
                scan = providerState.scan,
                models = providerState.models,
                usePersianDigits = usePersianDigits,
                onConfirmPaidProbes = { cap -> viewModel.confirmPaidProbes(cap) },
                onCancelScan = { viewModel.cancelProviderScan() }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "کلید موتور خواندن (r.jina.ai)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "این کلید فقط برای بازکردنِ لینک‌هایی لازم است که متنشان سمت مرورگر ساخته می‌شود (مانند Claude)؛ بدونِ آن کپیِ دستی متن همچنان کار می‌کند.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = readerKeyInput,
                    onValueChange = { readerKeyInput = it },
                    label = { Text("Reader API Key") },
                    placeholder = { Text("jina_...") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_key_field"),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = { viewModel.setReaderApiKey(readerKeyInput) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("reader_key_save_btn"),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    AdaptiveLabel("ذخیرهٔ کلید")
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Privacy & Data-Egress Transparency Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "حریم خصوصی و مسیرِ ارسالِ داده",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "هنگام بازکردن لینک اشتراک‌گذاری، صفحه مستقیماً از سرویسِ مبدأ خوانده می‌شود و در صورتِ نیاز آدرسِ لینک و متنِ صفحه برای خوانده شدن به r.jina.ai و api.allorigins.win فرستاده می‌شود.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "برای پالایش هوشمند، متنِ کاملِ مکالمه با کلیدِ APIِ خودتان به ارائه‌دهندهٔ پیکربندی‌شده (Google Gemini، OpenAI‎ (api.openai.com) یا Anthropic‎ (api.anthropic.com)) ارسال می‌شود؛ اگر متنِ لینکِ خوانده‌شده بی‌ساختار باشد، همان متن هم برای ساختاردهی به همان ارائه‌دهنده فرستاده می‌شود.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "گفتگوها، کلیدِ API و اسناد صادرشده در حافظهٔ این دستگاه محفوظ می‌مانند و پشتیبانِ ابریِ Android (Auto-Backup) برای آن‌ها ساخته نمی‌شود. در خروجی HTML/EPUB، تصویرهای اشتراکی ChatGPT از oaiusercontent.com دانلود می‌شوند.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "آرشیوِ پشتیبان محلی (Backup JSON) تنها با انتخاب خودِ شما ساخته می‌شود و به هیچ سروری فرستاده نمی‌شود.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Security Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "امنیت",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "قفل برنامه با قفل دستگاه",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "با هر بار باز شدن کامل برنامه، قفل دستگاه پرسیده می‌شود.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 16.sp
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = appLockEnabled,
                        onCheckedChange = { viewModel.setAppLockEnabled(it) },
                        enabled = deviceCredentialAvailable,
                        modifier = Modifier.testTag("settings_toggle_app_lock")
                    )
                }
                if (!deviceCredentialAvailable) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "برای روشن‌کردن قفل، اول روی گوشی الگو، پین یا گذرواژه تنظیم کن.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    )
                }
            }
        }

        if (accountEnabled) {
        Spacer(modifier = Modifier.height(14.dp))

        // Prominent Logout Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF450A0A).copy(alpha = 0.5f)),
            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = null,
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "خروج از حساب کاربری",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = Color(0xFFFEE2E2))
                            )
                            Text(
                                text = "خروج امن از نشست کاربری فعلی و بازگشت به صفحه ورود",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, color = Color(0xFFFCA5A5))
                            )
                        }
                    }
                    Button(
                        onClick = { showLogoutDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        AdaptiveLabel("خروج", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // About & Privacy Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "درباره AIChatExporter",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "سامانه تخصصی و بومی استخراج، پالایش هوشمند و صدور اسناد مکالمات مدل‌های بزرگ زبانی (ChatGPT، Claude، DeepSeek، Gemini، Perplexity و...)",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp)
                )

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "نسخهٔ برنامه: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("settings_version_line")
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "حالت محلی: گفتگوها و پشتیبان‌ها فقط در حافظهٔ همین دستگاه می‌مانند؛ بازکردنِ لینکِ اشتراک و پالایشِ هوشمند متن را به بیرون می‌فرستد، آن‌طور که در بالا نوشته شده است.",
                        style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFF10B981), fontSize = 10.5.sp)
                    )
                }
            }
        }
    }

    // Logout Confirmation Dialog
    if (accountEnabled) {
    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("خروج از حساب کاربری", fontWeight = FontWeight.Bold) },
            text = { Text("آیا مطمئن هستید که می‌خواهید از حساب کاربری خارج شوید؟ سوابق مکالمات و اسناد صادرشده شما در حافظه این دستگاه محفوظ خواهند ماند.") },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    AdaptiveLabel("خروج از حساب", itemCount = 2)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showLogoutDialog = false }) {
                    AdaptiveLabel("انصراف", itemCount = 2)
                }
            }
        )
    }
    }

    // Disconnect Confirmation Dialog
    if (driveEnabled) {
    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text("قطع اتصال گوگل", fontWeight = FontWeight.Bold) },
            text = { Text("اتصال برنامه به گوگل درایو قطع می‌شود؛ حساب و مکالمه‌های شما روی همین دستگاه می‌ماند.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        viewModel.disconnectGoogleAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    AdaptiveLabel("قطع اتصال", itemCount = 2)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDisconnectDialog = false }) {
                    AdaptiveLabel("انصراف", itemCount = 2)
                }
            }
        )
    }
    }

    // Appearance Reset Confirmation Dialog
    if (showResetAppearanceDialog) {
        AlertDialog(
            onDismissRequest = { showResetAppearanceDialog = false },
            title = { Text("بازنشانی تنظیمات ظاهر", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "همهٔ تنظیم‌های ظاهر — تم، اندازه و قلم متن عمومی، رنگ پایهٔ متن و تنظیم‌های محلی نوار ناوبری و مسیرنما — حذف می‌شوند و به پیش‌فرض بازمی‌گردند. تم به «آبسیدین نئون» برمی‌گردد."
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "حساب کاربری، کلیدهای API، مکالمه‌ها و اسناد صادرشده دست‌نخورده می‌مانند.",
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(AppThemePreset.OBSIDIAN.previewPrimary))
                            Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(AppThemePreset.OBSIDIAN.previewSecondary))
                            Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(AppThemePreset.OBSIDIAN.previewBg))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${AppThemePreset.OBSIDIAN.titleFa} • ${persianPercent(AppearanceDefaults.GLOBAL_TEXT_SCALE)} • ${AppearanceDefaults.FONT_FAMILY.titleFa}",
                            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.secondary)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetAppearanceDialog = false
                        viewModel.resetAppearanceSettings()
                    },
                    modifier = Modifier.testTag("reset_appearance_confirm"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    AdaptiveLabel("بازنشانی", itemCount = 2)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showResetAppearanceDialog = false }) {
                    AdaptiveLabel("انصراف", itemCount = 2)
                }
            }
        )
    }
}

/**
 * One component's local text settings: scale chips, family chips and the value that is actually
 * being drawn. The note above the controls states the precedence rule in the user's own words.
 */
@Composable
private fun LocalTextSettingsSection(
    title: String,
    scale: Float,
    family: AppFontFamilyPreset,
    effectiveScale: Float,
    effectiveFamily: AppFontFamilyPreset,
    scaleTagPrefix: String,
    familyTagPrefix: String,
    effectiveTag: String,
    onScaleSelected: (Float) -> Unit,
    onFamilySelected: (AppFontFamilyPreset) -> Unit
) {
    Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = "اگر اندازه یا قلم را در بخش عمومی بالا تغییر دهید، همان مقدار عمومی بر این تنظیم محلی مقدم می‌شود.",
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 10.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
    Spacer(modifier = Modifier.height(8.dp))

    Text("اندازهٔ متن:", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
    Spacer(modifier = Modifier.height(4.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LOCAL_TEXT_SCALES.forEach { option ->
            val isSelected = kotlin.math.abs(scale - option) < 0.01f
            OutlinedButton(
                onClick = { onScaleSelected(option) },
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .testTag("${scaleTagPrefix}_${(option * 100).roundToInt()}"),
                shape = RoundedCornerShape(8.dp),
                colors = if (isSelected) ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    contentColor = MaterialTheme.colorScheme.primary
                ) else ButtonDefaults.outlinedButtonColors(),
                border = BorderStroke(
                    if (isSelected) 1.5.dp else 1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF334155)
                ),
                contentPadding = PaddingValues(0.dp)
            ) {
                AdaptiveLabel(
                    text = persianPercent(option),
                    fontSize = 10.sp,
                    itemCount = LOCAL_TEXT_SCALES.size,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text("نوع قلم:", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
    Spacer(modifier = Modifier.height(4.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppFontFamilyPreset.values().forEach { preset ->
            val isSelected = family == preset
            OutlinedButton(
                onClick = { onFamilySelected(preset) },
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .testTag("${familyTagPrefix}_${preset.id}"),
                shape = RoundedCornerShape(8.dp),
                colors = if (isSelected) ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                    contentColor = MaterialTheme.colorScheme.secondary
                ) else ButtonDefaults.outlinedButtonColors(),
                border = BorderStroke(
                    if (isSelected) 1.5.dp else 1.dp,
                    if (isSelected) MaterialTheme.colorScheme.secondary else Color(0xFF334155)
                ),
                contentPadding = PaddingValues(0.dp)
            ) {
                AdaptiveLabel(
                    text = preset.titleFa,
                    fontSize = 9.5.sp,
                    itemCount = AppFontFamilyPreset.values().size,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = "مقدار فعال: ${persianPercent(effectiveScale)} • ${effectiveFamily.titleFa}",
        modifier = Modifier.testTag(effectiveTag),
        style = MaterialTheme.typography.labelSmall.copy(
            color = MaterialTheme.colorScheme.secondary,
            fontWeight = FontWeight.SemiBold
        )
    )
}

private val LOCAL_TEXT_SCALES = listOf(0.85f, 1.0f, 1.15f, 1.3f, 1.5f)

/** «۱٪» style percentage, in the Persian digits the rest of the screen uses. */
private fun persianPercent(scale: Float): String =
    BidiEngine.toPersianDigits((scale * 100).roundToInt().toString()) + "٪"

/** Which account action belongs on the settings card: a guest is offered a way IN, not out. */
internal enum class AccountAction { SIGN_IN_WITH_GOOGLE, SIGN_OUT }

internal fun accountAction(isGuest: Boolean): AccountAction =
    if (isGuest) AccountAction.SIGN_IN_WITH_GOOGLE else AccountAction.SIGN_OUT
