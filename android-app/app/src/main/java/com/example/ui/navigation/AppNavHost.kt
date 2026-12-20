package com.example.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.AuthRepository
import com.example.data.repository.SettingsRepository
import com.example.services.notification.NotificationHelper
import com.example.ui.screens.auth.AuthViewModel
import com.example.ui.screens.auth.OtpVerificationScreen
import com.example.ui.screens.auth.WelcomeAuthScreen
import com.example.ui.screens.diagnostics.DiagnosticsScreen
import com.example.ui.screens.history.HistoryScreen
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.home.HomeViewModel
import com.example.ui.screens.privacy.PrivacyScreen
import com.example.ui.screens.report.ReportScreen
import com.example.ui.screens.report.ReportViewModel
import com.example.ui.screens.safety.CybercrimeReportScreen
import com.example.ui.screens.safety.EvidencePackScreen
import com.example.ui.screens.safety.IdentityVerificationScreen
import com.example.ui.screens.safety.SafetyGuidanceScreen
import com.example.ui.screens.settings.AboutScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.SettingsViewModel
import com.example.ui.screens.transcript.TranscriptScreen
import com.example.ui.screens.verification.VerificationScreen
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBlueLight
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.TextMuted

data class BottomNavItem(
    val title: String,
    val route: String,
    val icon: ImageVector
)

val bottomNavItems = listOf(
    BottomNavItem("Shield", Screen.Home.route, Icons.Default.Shield),
    BottomNavItem("History", Screen.History.route, Icons.Default.History),
    BottomNavItem("Settings", Screen.Settings.route, Icons.Default.Settings)
)

@Composable
fun AppNavHost(
    analysisRepository: AnalysisRepository,
    settingsRepository: SettingsRepository,
    notificationHelper: NotificationHelper,
    authRepository: AuthRepository? = null,
    modifier: Modifier = Modifier,
    initialReportId: String? = null,
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val effectiveAuthRepo = remember {
        authRepository ?: AuthRepository(context.applicationContext)
    }

    androidx.compose.runtime.LaunchedEffect(initialReportId) {
        if (!initialReportId.isNullOrEmpty()) {
            navController.navigate(Screen.Report.createRoute(initialReportId))
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val showBottomBar = currentRoute in listOf(
        Screen.Home.route,
        Screen.History.route,
        Screen.Settings.route
    )

    // Back button behavior: Return to Shield/Home if on History or Settings
    BackHandler(enabled = currentRoute == Screen.History.route || currentRoute == Screen.Settings.route) {
        navController.navigate(Screen.Home.route) {
            popUpTo(Screen.Home.route) {
                inclusive = false
            }
            launchSingleTop = true
        }
    }

    val isLoggedIn = effectiveAuthRepo.isLoggedIn()
    val isSetupDone = settingsRepository.isSetupCompleted()

    val startDestination = when {
        !isLoggedIn -> Screen.WelcomeAuth.route
        !isSetupDone -> Screen.Setup.route
        else -> Screen.Home.route
    }

    val sharedAuthViewModel: AuthViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
        AuthViewModel(effectiveAuthRepo)
    }

    fun navigateToMainApp() {
        val targetRoute = if (settingsRepository.isSetupCompleted()) Screen.Home.route else Screen.Setup.route
        navController.navigate(targetRoute) {
            popUpTo(Screen.WelcomeAuth.route) { inclusive = true }
        }
    }

    val appLanguage by settingsRepository.appLanguage.collectAsStateWithLifecycle(initialValue = com.example.ui.theme.AppLanguage.ENGLISH)

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = GovSurface,
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = GovBorder,
                            shape = androidx.compose.ui.graphics.RectangleShape
                        )
                        .testTag("bottom_navigation_bar")
                ) {
                    bottomNavItems.forEach { item ->
                        val isSelected = currentRoute == item.route
                        val localizedTitle = when (item.route) {
                            Screen.Home.route -> com.example.ui.theme.AppStrings.get("nav_shield", appLanguage)
                            Screen.History.route -> com.example.ui.theme.AppStrings.get("nav_history", appLanguage)
                            Screen.Settings.route -> com.example.ui.theme.AppStrings.get("nav_settings", appLanguage)
                            else -> item.title
                        }
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                if (currentRoute != item.route) {
                                    navController.navigate(item.route) {
                                        popUpTo(Screen.Home.route) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = localizedTitle
                                )
                            },
                            label = {
                                Text(
                                    text = localizedTitle,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium
                                    )
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = GovBlue,
                                selectedTextColor = GovBlue,
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted,
                                indicatorColor = GovBlueLight.copy(alpha = 0.15f)
                            ),
                            modifier = Modifier.testTag("nav_item_${item.title.lowercase()}")
                        )
                    }
                }
            }
        },
        containerColor = GovBgLight,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding)
        ) {
            // Welcome Auth Screen
            composable(Screen.WelcomeAuth.route) {
                WelcomeAuthScreen(
                    viewModel = sharedAuthViewModel,
                    onOtpSent = {
                        navController.navigate(Screen.OtpVerification.route)
                    },
                    onAuthSuccess = {
                        navigateToMainApp()
                    }
                )
            }

            // OTP Verification Screen
            composable(Screen.OtpVerification.route) {
                OtpVerificationScreen(
                    viewModel = sharedAuthViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onAuthSuccess = {
                        navigateToMainApp()
                    }
                )
            }

            // Setup Screen
            composable(Screen.Setup.route) {
                val setupViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    com.example.ui.screens.setup.SetupViewModel(analysisRepository, settingsRepository)
                }
                com.example.ui.screens.setup.SetupScreen(
                    viewModel = setupViewModel,
                    onSetupComplete = {
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Setup.route) { inclusive = true }
                        }
                    }
                )
            }

            // Home Screen
            composable(Screen.Home.route) {
                val homeViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    HomeViewModel(analysisRepository, settingsRepository)
                }
                HomeScreen(
                    viewModel = homeViewModel,
                    appLanguage = appLanguage,
                    onOpenReport = { reportId -> navController.navigate(Screen.Report.createRoute(reportId)) },
                    onViewAllHistory = {
                        navController.navigate(Screen.History.route) {
                            popUpTo(Screen.Home.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenPrivacy = { navController.navigate(Screen.Privacy.route) },
                    onNavigateToCybercrimeReport = { navController.navigate(Screen.CybercrimeReport.createRoute()) },
                    onNavigateToIdentityVerification = { navController.navigate(Screen.IdentityVerification.createRoute()) },
                    onNavigateToEvidencePack = { reportId -> navController.navigate(Screen.EvidencePack.createRoute(reportId)) },
                    onNavigateToSafetyGuidance = { navController.navigate(Screen.SafetyGuidance.route) },
                    onNavigateToLiveAnalysis = { navController.navigate(Screen.LiveAnalysis.route) }
                )
            }

            // CFIC Unified WebSocket Live Analysis Screen
            composable(Screen.LiveAnalysis.route) {
                val cficRepo = remember {
                    com.example.data.repository.CficAudioAnalysisRepository(
                        context.applicationContext,
                        com.example.data.local.VoiceShieldDatabase.getInstance(context.applicationContext).callAnalysisDao(),
                        settingsRepository
                    )
                }
                val liveViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    com.example.ui.screens.live.LiveAnalysisViewModel(cficRepo)
                }
                com.example.ui.screens.live.LiveAnalysisScreen(
                    viewModel = liveViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenReport = { reportId -> navController.navigate(Screen.Report.createRoute(reportId)) }
                )
            }

            // History Screen
            composable(Screen.History.route) {
                HistoryScreen(
                    repository = analysisRepository,
                    onOpenReport = { reportId -> navController.navigate(Screen.Report.createRoute(reportId)) }
                )
            }

            // Settings Screen
            composable(Screen.Settings.route) {
                val settingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    SettingsViewModel(settingsRepository, effectiveAuthRepo)
                }
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onNavigateToPrivacy = { navController.navigate(Screen.Privacy.route) },
                    onNavigateToAbout = { navController.navigate(Screen.About.route) },
                    onNavigateToDiagnostics = { navController.navigate(Screen.Diagnostics.route) },
                    onLogout = {
                        sharedAuthViewModel.resetState()
                        navController.navigate(Screen.WelcomeAuth.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }

            // Diagnostics Screen
            composable(Screen.Diagnostics.route) {
                DiagnosticsScreen(
                    settingsRepository = settingsRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // About Screen
            composable(Screen.About.route) {
                AboutScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Privacy Screen
            composable(Screen.Privacy.route) {
                PrivacyScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Safety Hub Screens
            composable(Screen.CybercrimeReport.route) {
                CybercrimeReportScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.IdentityVerification.route) {
                IdentityVerificationScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Screen.EvidencePack.route,
                arguments = listOf(navArgument("reportId") { type = NavType.StringType })
            ) { backStackEntry ->
                val reportId = backStackEntry.arguments?.getString("reportId") ?: ""
                EvidencePackScreen(
                    reportId = reportId,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.SafetyGuidance.route) {
                SafetyGuidanceScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Voice Security Report
            composable(
                route = Screen.Report.route,
                arguments = listOf(navArgument("reportId") { type = NavType.StringType })
            ) { backStackEntry ->
                val reportId = backStackEntry.arguments?.getString("reportId") ?: ""
                val reportViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    ReportViewModel(analysisRepository)
                }
                ReportScreen(
                    reportId = reportId,
                    viewModel = reportViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToTranscript = { id ->
                        navController.navigate(Screen.Transcript.createRoute(id))
                    },
                    onNavigateToVerification = { id ->
                        navController.navigate(Screen.Verification.createRoute(id))
                    }
                )
            }

            // Transcript Screen
            composable(
                route = Screen.Transcript.route,
                arguments = listOf(navArgument("reportId") { type = NavType.StringType })
            ) { backStackEntry ->
                val reportId = backStackEntry.arguments?.getString("reportId") ?: ""
                val reportViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
                    ReportViewModel(analysisRepository)
                }
                TranscriptScreen(
                    reportId = reportId,
                    viewModel = reportViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Verification Screen
            composable(
                route = Screen.Verification.route,
                arguments = listOf(navArgument("reportId") { type = NavType.StringType })
            ) { backStackEntry ->
                val reportId = backStackEntry.arguments?.getString("reportId") ?: ""
                VerificationScreen(
                    reportId = reportId,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
    }
}
