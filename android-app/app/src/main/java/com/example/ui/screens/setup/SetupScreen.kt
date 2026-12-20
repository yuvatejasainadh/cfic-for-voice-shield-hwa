package com.example.ui.screens.setup

import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.SetupState
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SetupScreen(
    viewModel: SetupViewModel,
    onSetupComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val setupState by viewModel.setupState.collectAsStateWithLifecycle(initialValue = SetupState.NOT_CONFIGURED)
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val deviceProfile by viewModel.deviceProfile.collectAsStateWithLifecycle()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onFolderSelected(uri, context.contentResolver)
        }
    }

    val configuredFolder = deviceProfile.recordingFolder
    val initialPickerUri: Uri? = configuredFolder?.let { folder ->
        try {
            val docId = "primary:${folder.trim().trim('/')}"
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
        } catch (_: Exception) {
            null
        }
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = "Voice Shield Setup",
                subtitle = "Initial Configuration"
            )
        },
        containerColor = GovBgLight,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
                .testTag("setup_screen"),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(containerColor = GovSurface),
                border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (setupState) {
                        SetupState.NOT_CONFIGURED, SetupState.CHECKING_COMPATIBILITY -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .background(GovBlue.copy(alpha = 0.1f), RoundedCornerShape(36.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = GovBlue,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                            Text(
                                text = "Checking Device Compatibility",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Preparing Voice Shield for your device...\nValidating hardware call-recording strategy.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        SetupState.SUPPORTED, SetupState.WAITING_FOR_FOLDER_PERMISSION -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = RiskLowColor,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Device Compatible",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )

                            if (!configuredFolder.isNullOrBlank()) {
                                Card(
                                    shape = RoundedCornerShape(4.dp),
                                    colors = CardDefaults.cardColors(containerColor = GovBgLight),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = "Required Recording Folder:",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextMuted
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = configuredFolder,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = GovBlue
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "Please allow access to your phone's Call Recording folder to activate automatic scam protection.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            if (!errorMessage.isNullOrEmpty()) {
                                Text(
                                    text = errorMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RiskHighColor,
                                    textAlign = TextAlign.Center
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    Log.d("VOICE_REALTIME", "[VS-SETUP-PICKER] configuredFolder=$configuredFolder initialUri=$initialPickerUri")
                                    Log.d("VoiceShield", "[VS-SETUP] [VS-SETUP-PICKER] configuredFolder=$configuredFolder initialUri=$initialPickerUri")
                                    folderPickerLauncher.launch(initialPickerUri)
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("select_folder_button")
                            ) {
                                Icon(imageVector = Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Allow Folder Access", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }

                        SetupState.VALIDATING_FOLDER -> {
                            CircularProgressIndicator(color = GovBlue, modifier = Modifier.size(44.dp))
                            Text(
                                text = "Validating Folder Access...",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                        }

                        SetupState.READY -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = RiskLowColor,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Voice Shield is Ready",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Setup complete! Realtime call analysis and scam protection are active.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = onSetupComplete,
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("continue_button")
                            ) {
                                Text("Continue to Voice Shield", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }

                        SetupState.UNSUPPORTED_DEVICE -> {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = RiskHighColor,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Device Compatibility Check",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = errorMessage ?: "Voice Shield has not yet pre-validated call recording rules for '${viewModel.deviceInfo.manufacturer} ${viewModel.deviceInfo.model}'. You can continue in Guest/Offline mode.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.retryNetworkCheck() },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("retry_button")
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Re-check Compatibility", style = MaterialTheme.typography.titleSmall)
                            }
                            Button(
                                onClick = { viewModel.bypassCompatibilityAndContinue() },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovSurface),
                                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("bypass_button")
                            ) {
                                Text("Bypass & Continue as Guest", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            }
                        }

                        SetupState.NETWORK_ERROR -> {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = RiskHighColor,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Couldn't Check Compatibility",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = errorMessage ?: "Unable to connect to compatibility server at cfic-api.yuvatejasainadh.me. You can bypass and continue in offline mode.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.retryNetworkCheck() },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("retry_button")
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Try Again", style = MaterialTheme.typography.titleSmall)
                            }
                            Button(
                                onClick = { viewModel.bypassCompatibilityAndContinue() },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovSurface),
                                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("bypass_network_button")
                            ) {
                                Text("Bypass & Continue in Guest Mode", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
