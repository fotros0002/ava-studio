package com.ava.studio.core.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import androidx.navigation.NavType
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.feature.about.AboutScreen
import com.ava.studio.feature.account.AccountScreen
import com.ava.studio.feature.account.LoginScreen
import com.ava.studio.feature.dashboard.DashboardScreen
import com.ava.studio.feature.dashboard.RecordScreen
import com.ava.studio.feature.editor.EditorScreen
import com.ava.studio.feature.export.ExportScreen
import com.ava.studio.feature.help.HelpScreen
import com.ava.studio.feature.languages.LanguagesScreen
import com.ava.studio.feature.more.MoreScreen
import com.ava.studio.feature.player.PlayerScreen
import com.ava.studio.feature.recordings.RecordingsScreen
import com.ava.studio.feature.settings.SettingsScreen
import com.ava.studio.feature.texteditor.TextEditorScreen
import com.ava.studio.feature.transcription.TranscriptionScreen
import com.ava.studio.feature.transcripts.TranscriptsScreen

enum class TopLevelDest(
    /** Destination route pattern — used for selection matching. */
    val route: String,
    /** Route actually navigated to (base form, no placeholders). */
    val navigateRoute: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector
) {
    DASHBOARD("dashboard", "dashboard", "خانه", Icons.Outlined.Home, Icons.Filled.Home),
    RECORD("record", "record", "ضبط", Icons.Outlined.Mic, Icons.Filled.Mic),
    FILES("files", "files", "فایل‌ها", Icons.Outlined.Folder, Icons.Filled.Folder),
    TRANSCRIBE(
        "transcription?rid={rid}", "transcription", "تبدیل صوت به متن",
        Icons.Outlined.GraphicEq, Icons.Filled.GraphicEq
    ),
    MORE("more", "more", "بیشتر", Icons.Outlined.MoreHoriz, Icons.Filled.MoreHoriz)
}

private val topLevelRoutes = TopLevelDest.entries.map { it.route }.toSet()
private const val EDITOR_ROUTE = "editor?rid={rid}"

@Composable
fun AvaApp() {
    val navController = rememberNavControllerSafely()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                AvaRail(navController, currentRoute, Modifier)
                AvaNavHost(navController, Modifier.weight(1f))
            }
        } else {
            Scaffold(
                containerColor = avaColors().background,
                bottomBar = {
                    if (currentRoute in topLevelRoutes) {
                        AvaBottomBar(navController, currentRoute)
                    }
                }
            ) { padding ->
                AvaNavHost(navController, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun rememberNavControllerSafely(): NavHostController =
    androidx.navigation.compose.rememberNavController()

@Composable
private fun AvaBottomBar(navController: NavHostController, currentRoute: String?) {
    val colors = avaColors()
    NavigationBar(
        containerColor = colors.panel,
        contentColor = colors.text,
        tonalElevation = 8.dp
    ) {
        TopLevelDest.entries.forEach { dest ->
            val selected = currentRoute == dest.route
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(dest.navigateRoute) {
                        popUpTo(TopLevelDest.DASHBOARD.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    Icon(
                        if (selected) dest.activeIcon else dest.icon,
                        contentDescription = dest.label
                    )
                },
                label = { Text(dest.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.White,
                    selectedTextColor = colors.blue,
                    indicatorColor = colors.blue,
                    unselectedIconColor = colors.muted,
                    unselectedTextColor = colors.muted
                )
            )
        }
    }
}

@Composable
private fun AvaRail(navController: NavHostController, currentRoute: String?, modifier: Modifier) {
    val colors = avaColors()
    androidx.compose.foundation.layout.Column(modifier) {
        NavigationRail(
            containerColor = colors.panel,
            contentColor = colors.text
        ) {
            androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
            TopLevelDest.entries.forEach { dest ->
                val selected = currentRoute == dest.route
                NavigationRailItem(
                    selected = selected,
                    onClick = {
                        navController.navigate(dest.navigateRoute) {
                            popUpTo(TopLevelDest.DASHBOARD.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = {
                        Icon(
                            if (selected) dest.activeIcon else dest.icon,
                            contentDescription = dest.label
                        )
                    },
                    label = { Text(dest.label) }
                )
            }
        }
    }
}

@Composable
private fun AvaNavHost(navController: NavHostController, modifier: Modifier) {
    NavHost(
        navController = navController,
        startDestination = TopLevelDest.DASHBOARD.route,
        modifier = modifier
    ) {
        composable(TopLevelDest.DASHBOARD.route) {
            DashboardScreen(
                onOpenPlayer = { id -> navController.navigate("player/$id") },
                onOpenEditor = { id -> navController.navigate("editor?rid=$id") },
                onOpenFileTranscription = { navController.navigate("transcription") },
                onOpenLiveSpeech = { navController.navigate(TopLevelDest.RECORD.route) },
                onOpenTranscripts = { navController.navigate("transcripts") },
                onOpenLanguages = { navController.navigate("languages") },
                onTranscribeRequested = { id -> navController.navigate("transcription?rid=$id") }
            )
        }
        composable(TopLevelDest.RECORD.route) {
            RecordScreen(
                onTranscribeRequested = { id -> navController.navigate("transcription?rid=$id") }
            )
        }
        composable(TopLevelDest.FILES.route) {
            RecordingsScreen(
                onOpenPlayer = { id -> navController.navigate("player/$id") },
                onOpenEditor = { id -> navController.navigate("editor?rid=$id") },
                onTranscribe = { id -> navController.navigate("transcription?rid=$id") }
            )
        }
        composable(
            route = EDITOR_ROUTE,
            arguments = listOf(
                navArgument("rid") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            EditorScreen(
                onBack = { navController.popBackStack() },
                onOpenPlayer = { id -> navController.navigate("player/$id") }
            )
        }
        composable(
            route = "player/{rid}",
            arguments = listOf(navArgument("rid") { type = NavType.StringType })
        ) {
            PlayerScreen(
                onBack = { navController.popBackStack() },
                onTranscribe = { id -> navController.navigate("transcription?rid=$id") }
            )
        }
        composable(TopLevelDest.MORE.route) {
            MoreScreen(
                onOpenPlayer = { id -> navController.navigate("player/$id") },
                onOpenSettings = { navController.navigate("settings") },
                onOpenHelp = { navController.navigate("help") },
                onOpenAbout = { navController.navigate("about") },
                onOpenTranscription = { navController.navigate("transcription") },
                onOpenAccount = { navController.navigate("account") }
            )
        }
        composable("settings") { SettingsScreen(onBack = { navController.popBackStack() }) }
        composable("account") {
            AccountScreen(
                onBack = { navController.popBackStack() },
                onGoLogin = { navController.navigate("login") }
            )
        }
        composable("login") {
            LoginScreen(
                onBack = { navController.popBackStack() },
                onLoggedIn = {
                    navController.popBackStack("account", inclusive = false)
                    // بازگشت به حساب با دادهٔ تازه (refresh خودکار در initViewModel)
                }
            )
        }
        composable("help") { HelpScreen(onBack = { navController.popBackStack() }) }
        composable("about") { AboutScreen(onBack = { navController.popBackStack() }) }
        composable(
            route = "transcription?rid={rid}",
            arguments = listOf(
                navArgument("rid") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            TranscriptionScreen(
                recordingId = it.arguments?.getString("rid"),
                onBack = { navController.popBackStack() },
                onOpenTranscript = { tid -> navController.navigate("text-editor/$tid") },
                onOpenExport = { tid -> navController.navigate("export/$tid") }
            )
        }
        composable("transcripts") {
            TranscriptsScreen(
                onOpenEditor = { tid -> navController.navigate("text-editor/$tid") },
                onOpenExport = { tid -> navController.navigate("export/$tid") },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = "text-editor/{tid}",
            arguments = listOf(navArgument("tid") { type = NavType.StringType })
        ) {
            TextEditorScreen(
                transcriptId = it.arguments?.getString("tid") ?: "",
                onBack = { navController.popBackStack() },
                onOpenExport = { tid -> navController.navigate("export/$tid") }
            )
        }
        composable(
            route = "export/{tid}",
            arguments = listOf(navArgument("tid") { type = NavType.StringType })
        ) {
            ExportScreen(
                transcriptId = it.arguments?.getString("tid") ?: "",
                onBack = { navController.popBackStack() }
            )
        }
        composable("languages") { LanguagesScreen(onBack = { navController.popBackStack() }) }
    }
}
