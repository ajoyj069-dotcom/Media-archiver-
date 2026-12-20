package com.example.mediaarchiver.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Input
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.mediaarchiver.ui.home.HomeScreen
import com.example.mediaarchiver.ui.home.HomeViewModel
import com.example.mediaarchiver.ui.library.LibraryScreen
import com.example.mediaarchiver.ui.library.LibraryViewModel
import com.example.mediaarchiver.ui.queue.QueueScreen
import com.example.mediaarchiver.ui.queue.QueueViewModel
import com.example.mediaarchiver.ui.selection.SelectionScreen
import com.example.mediaarchiver.ui.selection.SelectionViewModel
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object SelectionRoute

@Serializable
data object QueueRoute

@Serializable
data object LibraryRoute

private data class NavTab(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val badgeCount: Int = 0
)

@Composable
fun ArchiverNavHost(
    sharedText: String?,
    onSharedTextConsumed: () -> Unit,
    navController: NavHostController = rememberNavController()
) {
    val homeViewModel: HomeViewModel = hiltViewModel()
    val selectionViewModel: SelectionViewModel = hiltViewModel()
    val queueViewModel: QueueViewModel = hiltViewModel()
    val libraryViewModel: LibraryViewModel = hiltViewModel()

    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val queueState by queueViewModel.uiState.collectAsStateWithLifecycle()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            homeViewModel.onSharedTextReceived(sharedText)
            navController.navigate(HomeRoute) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            onSharedTextConsumed()
        }
    }

    val tabs = listOf(
        NavTab(
            route = HomeRoute,
            labelRes = R.string.nav_home,
            selectedIcon = Icons.AutoMirrored.Rounded.Input,
            unselectedIcon = Icons.AutoMirrored.Outlined.Input,
            testTag = "nav_home_tab"
        ),
        NavTab(
            route = SelectionRoute,
            labelRes = R.string.nav_select,
            selectedIcon = Icons.Rounded.GridView,
            unselectedIcon = Icons.Outlined.GridView,
            testTag = "nav_select_tab",
            badgeCount = homeState.stagedCount
        ),
        NavTab(
            route = QueueRoute,
            labelRes = R.string.nav_queue,
            selectedIcon = Icons.Rounded.Download,
            unselectedIcon = Icons.Outlined.Download,
            testTag = "nav_queue_tab",
            badgeCount = queueState.activeCount
        ),
        NavTab(
            route = LibraryRoute,
            labelRes = R.string.nav_library,
            selectedIcon = Icons.Rounded.PhotoLibrary,
            unselectedIcon = Icons.Outlined.PhotoLibrary,
            testTag = "nav_library_tab"
        )
    )

    fun navigateToTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        tabs.forEach { tab ->
                            val selected = destination?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = { TabIcon(tab = tab, selected = selected) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        tabs.forEach { tab ->
                            val selected = destination?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = { TabIcon(tab = tab, selected = selected) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            viewModel = homeViewModel,
                            onNavigateToSelection = { navigateToTab(SelectionRoute) }
                        )
                    }
                    composable<SelectionRoute> {
                        SelectionScreen(
                            viewModel = selectionViewModel,
                            onNavigateToHome = { navigateToTab(HomeRoute) },
                            onNavigateToQueue = { navigateToTab(QueueRoute) }
                        )
                    }
                    composable<QueueRoute> {
                        QueueScreen(
                            viewModel = queueViewModel,
                            onNavigateToHome = { navigateToTab(HomeRoute) }
                        )
                    }
                    composable<LibraryRoute> {
                        LibraryScreen(
                            viewModel = libraryViewModel,
                            onNavigateToHome = { navigateToTab(HomeRoute) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: NavTab, selected: Boolean) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    val label = stringResource(tab.labelRes)
    if (tab.badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(text = if (tab.badgeCount > 99) "99+" else tab.badgeCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = label)
    }
}
