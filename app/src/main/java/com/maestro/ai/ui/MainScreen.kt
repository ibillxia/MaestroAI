package com.maestro.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.maestro.ai.data.S
import com.maestro.ai.player.MusicPlayerManager
import android.os.Build
import com.maestro.ai.ui.discover.DiscoverListScreen
import com.maestro.ai.ui.discover.DjModeScreen
import com.maestro.ai.ui.discover.PromptedRecScreen
import com.maestro.ai.ui.discover.SceneRecScreen
import com.maestro.ai.ui.player.MiniPlayerBar
import com.maestro.ai.ui.player.PlayerScreen
import com.maestro.ai.ui.profile.LocalMusicScreen
import com.maestro.ai.ui.profile.ProfileScreen
import com.maestro.ai.ui.profile.RecentPlaysScreen
import com.maestro.ai.ui.profile.SettingsScreen
import com.maestro.ai.ui.profile.WeeklyReportScreen
import com.maestro.ai.ui.recommend.RecommendScreen

enum class BottomTab(
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Recommend("recommend", Icons.Filled.Home, Icons.Outlined.Home),
    Discover("discover", Icons.Filled.Explore, Icons.Outlined.Explore),
    Profile("profile", Icons.Filled.Person, Icons.Outlined.Person);

    val label: String get() = when (this) {
        Recommend -> S.tabRecommend
        Discover -> S.tabDiscover
        Profile -> S.tabProfile
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val playerState by MusicPlayerManager.state.collectAsState()
    var showFullPlayer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        MusicPlayerManager.init(context)
    }

    // Media notification permission (Android 13+); without it
    // background playback still works, just no notification UI.
    if (Build.VERSION.SDK_INT >= 33) {
        val notificationPermission =
            rememberPermissionState(android.Manifest.permission.POST_NOTIFICATIONS)
        LaunchedEffect(Unit) {
            if (!notificationPermission.isGranted) {
                notificationPermission.launchPermissionRequest()
            }
        }
    }

    if (showFullPlayer && playerState.currentSong != null) {
        PlayerScreen(onDismiss = { showFullPlayer = false })
        return
    }

    // Hide bottom bar on sub-pages (scene/chat/dj)
    val showBottomBar = currentRoute in listOf("recommend", "discover", "profile")

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Column {
                    if (playerState.currentSong != null) {
                        MiniPlayerBar(onTap = { showFullPlayer = true })
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        BottomTab.entries.forEach { tab ->
                            val selected = when (tab) {
                                BottomTab.Discover -> currentRoute?.startsWith("discover") == true
                                else -> currentRoute == tab.route
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                )
                            )
                        }
                    }
                }
            } else {
                // Still show mini player on sub-pages
                if (playerState.currentSong != null) {
                    MiniPlayerBar(onTap = { showFullPlayer = true })
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomTab.Recommend.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("recommend") {
                RecommendScreen()
            }
            // Discover: list page
            composable("discover") {
                DiscoverListScreen(
                    onNavigateScene = { navController.navigate("discover/scene") },
                    onNavigateChat = { navController.navigate("discover/chat") },
                    onNavigateDj = { navController.navigate("discover/dj") }
                )
            }
            // Discover sub-pages
            composable("discover/scene") {
                SceneRecScreen(onBack = { navController.navigateUp() })
            }
            composable("discover/chat") {
                PromptedRecScreen(onBack = { navController.navigateUp() })
            }
            composable("discover/dj") {
                DjModeScreen(onBack = { navController.navigateUp() })
            }
            composable("profile") {
                ProfileScreen(
                    onOpenSettings = { navController.navigate("profile/settings") },
                    onOpenLocalMusic = { navController.navigate("profile/local-music") },
                    onOpenRecentPlays = { navController.navigate("profile/recent") }
                )
            }
            composable("profile/settings") {
                SettingsScreen(onBack = { navController.navigateUp() })
            }
            composable("profile/local-music") {
                LocalMusicScreen(onBack = { navController.navigateUp() })
            }
            composable("profile/recent") {
                RecentPlaysScreen(
                    onBack = { navController.navigateUp() },
                    onOpenReport = { navController.navigate("profile/recent/report") }
                )
            }
            composable("profile/recent/report") {
                WeeklyReportScreen(onBack = { navController.navigateUp() })
            }
        }
    }
}
