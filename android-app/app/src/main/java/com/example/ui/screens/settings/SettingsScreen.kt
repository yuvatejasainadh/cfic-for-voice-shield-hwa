package com.example.ui.screens.settings

import com.example.ui.theme.AppLanguage
import com.example.ui.theme.AppStrings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Folder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext

import androidx.compose.material.icons.filled.Troubleshoot

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateToPrivacy: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToDiagnostics: () -> Unit = {},
    onLogout: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val autoRecordCalls by viewModel.autoRecordCalls.collectAsStateWithLifecycle()
    val callRecordingsUri by viewModel.callRecordingsUri.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            viewModel.setAutoRecordCalls(true)
        } else {
            viewModel.setAutoRecordCalls(true)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            } catch (_: Exception) {}
            viewModel.setCallRecordingsUri(uri.toString())
            Toast.makeText(context, "Recordings folder linked successfully.", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = AppStrings.get("nav_settings", appLanguage),
                subtitle = ""
            )
        },
        containerColor = GovBgLight,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(top = 0.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .testTag("settings_screen")
        ) {
            userProfile?.let { profile ->
                item {
                    Text(
                        text = "ACCOUNT PROFILE",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    Card(
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = GovBlue,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.phoneNumber.ifEmpty { "Verified User" },
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = TextPrimary)
                                    )
                                    Text(
                                        text = "Firebase UID: ${profile.uid.take(12)}...",
                                        style = MaterialTheme.typography.bodySmall.copy(color = TextMuted)
                                    )
                                }
                                Text(
                                    text = "VERIFIED",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = com.example.ui.theme.RiskLowColor
                                    ),
                                    modifier = Modifier
                                        .background(com.example.ui.theme.RiskLowContainer, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // App Display Language Card
            item {
                Text(
                    text = AppStrings.get("language_setting", appLanguage).uppercase(java.util.Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth().testTag("app_language_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = AppStrings.get("language_setting_sub", appLanguage),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppLanguage.entries.forEach { lang ->
                                val isSelected = appLanguage == lang
                                androidx.compose.material3.Button(
                                    onClick = { viewModel.setAppLanguage(lang) },
                                    shape = RoundedCornerShape(4.dp),
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = if (isSelected) GovBlue else GovSurface,
                                        contentColor = if (isSelected) androidx.compose.ui.graphics.Color.White else TextPrimary
                                    ),
                                    border = if (!isSelected) androidx.compose.foundation.BorderStroke(1.dp, GovBorder) else null,
                                    modifier = Modifier.weight(1f).height(40.dp)
                                ) {
                                    Text(
                                        text = "${lang.flag} ${lang.displayName}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "SECURITY PREFERENCES",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )
                
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        SettingToggleRow(
                            title = "Security Alerts",
                            subtitle = "Receive push notifications for detected high-risk calls.",
                            icon = Icons.Default.Notifications,
                            checked = notificationsEnabled,
                            onCheckedChange = { viewModel.setNotificationsEnabled(it) }
                        )
                        HorizontalDivider(color = GovBorder)
                        SettingToggleRow(
                            title = "Auto Analyze Calls",
                            subtitle = "Automatically analyze supported system call recordings after your calls end.",
                            icon = Icons.Default.Call,
                            checked = autoRecordCalls,
                            onCheckedChange = { isChecked ->
                                if (isChecked) {
                                    val perms = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                        arrayOf(
                                            Manifest.permission.READ_PHONE_STATE,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                            Manifest.permission.READ_MEDIA_AUDIO
                                        )
                                    } else {
                                        arrayOf(
                                            Manifest.permission.READ_PHONE_STATE,
                                            Manifest.permission.READ_EXTERNAL_STORAGE
                                        )
                                    }
                                    permissionsLauncher.launch(perms)
                                } else {
                                    viewModel.setAutoRecordCalls(false)
                                }
                            }
                        )
                        if (autoRecordCalls) {
                            HorizontalDivider(color = GovBorder)
                            SettingActionRow(
                                title = "Call Recordings Folder",
                                icon = Icons.Default.Folder,
                                subtitle = if (callRecordingsUri != null) "Custom folder linked" else "Auto-detecting (Music/PhoneRecord)",
                                onClick = { folderPickerLauncher.launch(null) }
                            )
                        }
                    }
                }
            }

            item {
                val cficUrl by viewModel.cficWebSocketUrl.collectAsStateWithLifecycle()
                val cficKey by viewModel.cficApiKey.collectAsStateWithLifecycle()
                var showKeyEditDialog by remember { mutableStateOf(false) }

                Text(
                    text = "CFIC UNIFIED WEBSOCKET CONFIGURATION",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        SettingActionRow(
                            title = "WebSocket Audio Analysis Endpoint",
                            icon = Icons.Default.Security,
                            subtitle = cficUrl,
                            onClick = {}
                        )
                        HorizontalDivider(color = GovBorder)
                        SettingActionRow(
                            title = "API Key Authentication (X-API-Key)",
                            icon = Icons.Default.Lock,
                            subtitle = if (cficKey.isBlank()) "No custom key set (Using system default)" else "Custom X-API-Key set (${cficKey.take(4)}****)",
                            onClick = { showKeyEditDialog = true }
                        )
                    }
                }

                if (showKeyEditDialog) {
                    var keyInputText by remember { mutableStateOf(cficKey) }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showKeyEditDialog = false },
                        title = { Text("Configure CFIC API Key") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Enter X-API-Key for wss://cfic-api.yuvatejasainadh.me/ws/analyze:")
                                androidx.compose.material3.OutlinedTextField(
                                    value = keyInputText,
                                    onValueChange = { keyInputText = it },
                                    label = { Text("X-API-Key") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    viewModel.setCficApiKey(keyInputText)
                                    showKeyEditDialog = false
                                }
                            ) {
                                Text("Save Key")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { showKeyEditDialog = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }

            item {
                val currentMode by viewModel.analysisMode.collectAsStateWithLifecycle()

                Text(
                    text = "DEFAULT STREAMING ANALYSIS MODE",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Choose default pipeline mode for new live audio streaming sessions:",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            com.example.ui.screens.live.ModeChip(
                                mode = com.example.data.remote.CficAnalysisMode.DEEPFAKE_DETECTION,
                                icon = Icons.Default.Security,
                                label = "Deepfake (Default)",
                                selected = currentMode == com.example.data.remote.CficAnalysisMode.DEEPFAKE_DETECTION,
                                enabled = true,
                                onClick = { viewModel.setAnalysisMode(com.example.data.remote.CficAnalysisMode.DEEPFAKE_DETECTION) },
                                modifier = Modifier.weight(1f)
                            )

                            com.example.ui.screens.live.ModeChip(
                                mode = com.example.data.remote.CficAnalysisMode.RISK_ASSESSMENT,
                                icon = Icons.Default.Info,
                                label = "Risk & Fraud",
                                selected = currentMode == com.example.data.remote.CficAnalysisMode.RISK_ASSESSMENT,
                                enabled = true,
                                onClick = { viewModel.setAnalysisMode(com.example.data.remote.CficAnalysisMode.RISK_ASSESSMENT) },
                                modifier = Modifier.weight(1f)
                            )

                            com.example.ui.screens.live.ModeChip(
                                mode = com.example.data.remote.CficAnalysisMode.COMBINED,
                                icon = Icons.Default.Update,
                                label = "Combined",
                                selected = currentMode == com.example.data.remote.CficAnalysisMode.COMBINED,
                                enabled = true,
                                onClick = { viewModel.setAnalysisMode(com.example.data.remote.CficAnalysisMode.COMBINED) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "ABOUT",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )
                
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        SettingActionRow(
                            title = "Privacy Policy",
                            icon = Icons.Default.Lock,
                            onClick = onNavigateToPrivacy
                        )
                        HorizontalDivider(color = GovBorder)
                        SettingActionRow(
                            title = "System Update",
                            icon = Icons.Default.Update,
                            subtitle = "VoiceShield Core v1.1.0 - Up to date",
                            onClick = {}
                        )
                        HorizontalDivider(color = GovBorder)
                        SettingActionRow(
                            title = "System Diagnostics & Call Status",
                            icon = Icons.Default.Troubleshoot,
                            subtitle = "View background engine, telephony events & recording discovery",
                            onClick = onNavigateToDiagnostics
                        )
                        HorizontalDivider(color = GovBorder)
                        SettingActionRow(
                            title = "About VoiceShield",
                            icon = Icons.Default.Info,
                            onClick = onNavigateToAbout
                        )
                    }
                }
            }

            // TEST VOICE ALERTS & TTS SPEAKOUT Card
            item {
                val context = androidx.compose.ui.platform.LocalContext.current
                Text(
                    text = "TESTING & DIAGNOSTICS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth().testTag("settings_test_tts_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = GovBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "TEST VOICE ALERTS & TTS SPEAKOUT",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                                color = GovBlue
                            )
                        }
                        Text(
                            text = "Tap a button to trigger a simulated deepfake alert and verify spoken voice warnings in your language:",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            androidx.compose.material3.Button(
                                onClick = {
                                    com.example.services.notification.NotificationHelper(context)
                                        .showRiskAlertNotification("test-te-101", 88, "AI Voice Clone Detected (Telugu Alert)")
                                    com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                        .speakAlert(language = "te", isDeepfake = true, riskScore = 88)
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text("Telugu (తెలుగు)", style = MaterialTheme.typography.labelSmall)
                            }

                            androidx.compose.material3.Button(
                                onClick = {
                                    com.example.services.notification.NotificationHelper(context)
                                        .showRiskAlertNotification("test-hi-102", 88, "AI Voice Clone Detected (Hindi Alert)")
                                    com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                        .speakAlert(language = "hi", isDeepfake = true, riskScore = 88)
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text("Hindi (हिंदी)", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        androidx.compose.material3.Button(
                            onClick = {
                                com.example.services.notification.NotificationHelper(context)
                                    .showRiskAlertNotification("test-en-103", 88, "AI Voice Clone Detected (English Alert)")
                                com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                    .speakAlert(language = "en", isDeepfake = true, riskScore = 88)
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = GovSurface),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text("English Voice Alert", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.RiskHighColor.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SettingActionRow(
                        title = "Log Out of VoiceShield",
                        icon = Icons.Default.Lock,
                        subtitle = "Sign out from Firebase and clear local session data",
                        onClick = {
                            viewModel.logout()
                            onLogout()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingToggleRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GovBlue,
            modifier = Modifier.padding(end = 16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GovSurface,
                checkedTrackColor = GovBlue,
                uncheckedThumbColor = GovBorder,
                uncheckedTrackColor = GovSurface,
                uncheckedBorderColor = GovBorder
            )
        )
    }
}

@Composable
fun SettingActionRow(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GovBlue,
            modifier = Modifier.padding(end = 16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextMuted
        )
    }
}
