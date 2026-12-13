package com.ava.studio.core.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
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
import com.ava.studio.feature.dashboard.RecordScreen
import com.ava.studio.feature.editor.EditorScreen
import com.ava.studio.feature.help.HelpScreen
import com.ava.studio.feature.more.MoreScreen
import com.ava.studio.feature.player.PlayerScreen
import com.ava.studio.feature.recordings.RecordingsScreen
import com.ava.studio.feature.settings.SettingsScreen

/**
 * Redesign 2026-12-14 — bottom navigation per the reference art:
 *   ضبط (Record, active) | فایل‌ها (Files) | تنظیمات (Settings) | راهنما (Help)
 *
 * The record screen IS the home screen now (recording studio + recent
 * recordings). The editor is reachable in one tap from the Files toolbar,
 * the recording menus, and the new Edit button on the player detail page.
 * The "more" hub remains available from the header hamburger menu.
 */
enum class TopLevelDest(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector
) {
    RECORD("record", "ضبط", Icons.Outlined.Mic, Icons.Filled.Mic),
    FILES("files", "فایل‌ها", Icons.Outlined.Folder, Icons.Filled.Folder),
    SETTINGS("settings", "تنظیمات", Icons.Outlined.Settings, Icons.Filled.Settings),
    HELP("help", "راهنما", Icons.Outlined.HelpOutline, Icons.Filled.HelpOutline)
}

private val topLevelRoutes = TopLevelDest.entries.map { it.route }.toSet()
private const val EDITOR_ROUTE = "editor?rid={rid}"

/**
 * QA fix: the editor destination is registered with an optional query argument
 * ("editor?rid={rid}"), so the raw route never equals the tab's "editor".
 * Route identity is therefore compared ignoring query placeholders.
 */
private fun baseRoute(route: String?): String? = route?.substringBefore('?')

@Composable
fun AvaApp() {
    val navController = rememberNavControllerSafely()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = baseRoute(backStackEntry?.destination?.route)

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

/** Tab navigation with the standard save/restore semantics. */
private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(TopLevelDest.RECORD.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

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
                onClick = { navController.navigateTab(dest.route) },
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
                    onClick = { navController.navigateTab(dest.route) },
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
        startDestination = TopLevelDest.RECORD.route,
        modifier = modifier
    ) {
        composable(TopLevelDest.RECORD.route) {
            RecordScreen(
                onOpenPlayer = { id ->
                    navController.navigate("player/$id")
                },
                onOpenEditor = { id -> navController.navigate("editor?rid=$id") },
                onOpenSettings = { navController.navigateTab(TopLevelDest.SETTINGS.route) },
                onOpenFiles = { navController.navigateTab(TopLevelDest.FILES.route) },
                onOpenMore = { navController.navigate("more") }
            )
        }
        composable(TopLevelDest.FILES.route) {
            RecordingsScreen(
                onOpenPlayer = { id -> navController.navigate("player/$id") },
                onOpenEditor = { id -> navController.navigate("editor?rid=$id") }
            )
        }
        composable(TopLevelDest.SETTINGS.route) {
            SettingsScreen(showBack = false, onBack = {})
        }
        composable(TopLevelDest.HELP.route) {
            HelpScreen(
                showBack = false,
                onBack = {},
                onOpenAbout = { navController.navigate("about") }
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
                onOpenEditor = { id -> navController.navigate("editor?rid=$id") }
            )
        }
        composable("more") {
            MoreScreen(
                onOpenPlayer = { id -> navController.navigate("player/$id") },
                onOpenSettings = { navController.navigateTab(TopLevelDest.SETTINGS.route) },
                onOpenHelp = { navController.navigateTab(TopLevelDest.HELP.route) },
                onOpenAbout = { navController.navigate("about") }
            )
        }
        composable("about") { AboutScreen(onBack = { navController.popBackStack() }) }
    }
}
