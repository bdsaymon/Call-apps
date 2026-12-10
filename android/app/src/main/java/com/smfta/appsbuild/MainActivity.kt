package com.smfta.appsbuild

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smfta.appsbuild.ui.navigation.Screen
import com.smfta.appsbuild.ui.screens.*
import com.smfta.appsbuild.ui.theme.GraphiteBlack
import com.smfta.appsbuild.ui.theme.SmftaBottomNavBar
import com.smfta.appsbuild.ui.theme.SmftaTheme
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()
        setContent {
            SmftaTheme {
                val vm: MainViewModel = viewModel()
                val navController = rememberNavController()
                val settings by vm.settings.collectAsState()
                val backStack by navController.currentBackStackEntryAsState()
                val currentRoute = backStack?.destination?.route ?: Screen.Splash.route

                val navigateTo: (String) -> Unit = { route ->
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                }
                val goBack: () -> Unit = { navController.popBackStack() }

                val showBottomBar = currentRoute in setOf(
                    Screen.Overview.route,
                    Screen.ImportProject.route,
                    Screen.BuildApk.route,
                    Screen.AiFixer.route,
                    Screen.ProjectLibrary.route
                )

                Scaffold(
                    containerColor = GraphiteBlack,
                    bottomBar = {
                        if (showBottomBar) {
                            SmftaBottomNavBar(
                                currentRoute = currentRoute,
                                onNavigate = { route ->
                                    navController.navigate(route) {
                                        popUpTo(Screen.Overview.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = Screen.Splash.route,
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable(Screen.Splash.route) {
                            SplashScreen(
                                onboardingDone = settings.onboardingCompleted,
                                hasUser = settings.userEmail.isNotBlank(),
                                onNavigate = { dest ->
                                    navController.navigate(dest) {
                                        popUpTo(Screen.Splash.route) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(Screen.Onboarding.route) {
                            OnboardingScreen(
                                onFinish = {
                                    vm.completeOnboarding()
                                    navController.navigate(Screen.Auth.route) {
                                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(Screen.Auth.route) {
                            AuthScreen(
                                vm = vm,
                                onAuthenticated = {
                                    navController.navigate(Screen.Overview.route) {
                                        popUpTo(Screen.Auth.route) { inclusive = true }
                                    }
                                },
                                onContinueOffline = {
                                    navController.navigate(Screen.Overview.route) {
                                        popUpTo(Screen.Auth.route) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(Screen.Overview.route) { OverviewDashboardScreen(vm, navigateTo) }
                        composable(Screen.ImportProject.route) { ImportProjectScreen(goBack, navigateTo) }
                        composable(Screen.ZipImport.route) { ZipImportScreen(vm, goBack, navigateTo) }
                        composable(Screen.HtmlImport.route) { HtmlImportScreen(vm, goBack, navigateTo) }
                        composable(Screen.ApkImport.route) { ApkImportScreen(vm, goBack, navigateTo) }
                        composable(Screen.AabImport.route) { AabImportScreen(vm, goBack, navigateTo) }
                        composable(Screen.GitHubConnection.route) { GitHubConnectionScreen(vm, goBack, navigateTo) }
                        composable(Screen.RepositoryBrowser.route) { RepositoryBrowserScreen(vm, goBack, navigateTo) }
                        composable(Screen.BranchSelection.route) { BranchSelectionScreen(vm, goBack, navigateTo) }
                        composable(Screen.BuildConfiguration.route) { BuildConfigurationScreen(vm, goBack, navigateTo) }
                        composable(Screen.BuildApk.route) { BuildApkScreen(vm, goBack, navigateTo) }
                        composable(Screen.CloudBuild.route) { CloudBuildScreen(vm, goBack, navigateTo) }
                        composable(Screen.LiveBuildLogs.route) { LiveBuildLogsScreen(vm, goBack, navigateTo) }
                        composable(Screen.BuildResults.route) { BuildResultsScreen(vm, goBack, navigateTo) }
                        composable(Screen.AiFixer.route) { AiFixerScreen(vm, goBack, navigateTo) }
                        composable(Screen.AiProviderSettings.route) { AiProviderSettingsScreen(vm, goBack) }
                        composable(Screen.LivePreview.route) { LivePreviewScreen(vm, goBack) }
                        composable(Screen.ApkInspector.route) { ApkInspectorScreen(vm, goBack) }
                        composable(Screen.ApkTools.route) { ApkToolsScreen(vm, goBack, navigateTo) }
                        composable(Screen.ProjectLibrary.route) { ProjectLibraryScreen(vm, goBack, navigateTo) }
                        composable(Screen.ApkLibrary.route) { ApkLibraryScreen(vm, goBack) }
                        composable(Screen.BuildHistory.route) { BuildHistoryScreen(vm, goBack, navigateTo) }
                        composable(Screen.Notifications.route) { NotificationsScreen(vm, goBack) }
                        composable(Screen.UserProfile.route) { UserProfileScreen(vm, goBack, navigateTo) }
                        composable(Screen.Settings.route) { SettingsScreen(vm, goBack, navigateTo) }
                        composable(Screen.SecurityPrivacy.route) { SecurityPrivacyScreen(vm, goBack) }
                        composable(Screen.About.route) { AboutScreen(goBack) }
                        composable(Screen.WebsiteToApk.route) { WebsiteToApkScreen(vm, goBack, navigateTo) }
                        composable(Screen.AppBrandingStudio.route) { AppBrandingStudioScreen(vm, goBack, navigateTo) }
                        composable(Screen.BuildQueue.route) { BuildQueueScreen(vm, goBack, navigateTo) }
                        composable(Screen.SystemDiagnostics.route) { SystemDiagnosticsScreen(vm, goBack) }
                        composable(Screen.SecurityCenter.route) { SecurityCenterScreen(vm, goBack, navigateTo) }
                        composable(Screen.SigningManager.route) { SigningManagerScreen(vm, goBack) }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
