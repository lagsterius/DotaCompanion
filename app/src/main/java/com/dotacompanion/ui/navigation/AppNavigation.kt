package com.dotacompanion.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dotacompanion.R
import com.dotacompanion.notifications.NotificationDeepLink
import com.dotacompanion.ui.components.DotaScaffoldBackground
import com.dotacompanion.ui.favorites.FavoritesScreen
import com.dotacompanion.ui.heroes.HeroDetailScreen
import com.dotacompanion.ui.live.LiveScreen
import com.dotacompanion.ui.matches.MatchDetailScreen
import com.dotacompanion.ui.news.NewsScreen
import com.dotacompanion.ui.players.PlayerDetailScreen
import com.dotacompanion.ui.settings.SettingsScreen
import com.dotacompanion.ui.teams.TeamDetailScreen
import com.dotacompanion.ui.theme.DotaBlack
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.tournaments.TournamentDetailScreen
import com.dotacompanion.ui.tournaments.TournamentsScreen
import com.dotacompanion.ui.wiki.WikiScreen

sealed class Dest(
    val route: String,
    @StringRes val labelRes: Int? = null,
    val icon: ImageVector? = null,
) {
    data object Tournaments : Dest("tournaments", R.string.nav_tournaments, Icons.Filled.EmojiEvents)
    data object Live : Dest("live", R.string.nav_live, Icons.Filled.SportsEsports)
    data object News : Dest("news", R.string.nav_news, Icons.Filled.Newspaper)
    data object Wiki : Dest("wiki", R.string.nav_wiki, Icons.AutoMirrored.Filled.MenuBook)
    data object Settings : Dest("settings", R.string.settings, Icons.Filled.Settings)
    data object Favorites : Dest("favorites", R.string.nav_favorites, Icons.Filled.Star)
    data object TournamentDetail : Dest("tournament/{id}") {
        fun create(id: String) = "tournament/${TournamentNavId.encode(id)}"
    }
    data object TeamDetail : Dest("team/{id}") {
        fun create(id: Long) = "team/$id"
    }
    data object PlayerDetail : Dest("player/{id}") {
        fun create(id: Long) = "player/$id"
    }
    data object MatchDetail : Dest("match/{id}") {
        fun create(id: Long) = "match/$id"
    }
    data object HeroDetail : Dest("hero/{id}") {
        fun create(id: Int) = "hero/$id"
    }
}

private val bottomItems = listOf(
    Dest.Tournaments,
    Dest.Live,
    Dest.News,
    Dest.Wiki,
    Dest.Settings,
)

@Composable
fun DotaAppNav(
    pendingDeepLink: NotificationDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottom = bottomItems.any { it.route == currentRoute }

    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        when (link) {
            is NotificationDeepLink.Match ->
                navController.navigate(Dest.MatchDetail.create(link.matchId))
            is NotificationDeepLink.Tournament ->
                navController.navigate(Dest.TournamentDetail.create(link.tournamentId))
            is NotificationDeepLink.Team ->
                navController.navigate(Dest.TeamDetail.create(link.teamId))
            NotificationDeepLink.LiveTab ->
                navController.navigate(Dest.Live.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
        }
        onDeepLinkConsumed()
    }

    DotaScaffoldBackground {
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            // Avoid status-bar padding here: detail TopAppBars already inset themselves,
            // so Scaffold top insets were creating an empty gap above them.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBottom) {
                    NavigationBar(containerColor = DotaBlack.copy(alpha = 0.94f)) {
                        bottomItems.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(dest.icon!!, contentDescription = null)
                                },
                                label = { Text(stringResource(dest.labelRes!!)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = DotaGold,
                                    selectedTextColor = DotaGold,
                                    unselectedIconColor = DotaMuted,
                                    unselectedTextColor = DotaMuted,
                                    indicatorColor = DotaCream.copy(alpha = 0.08f),
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = Dest.Tournaments.route,
                modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            ) {
                composable(Dest.Tournaments.route) {
                    TournamentsScreen(
                        onOpenTournament = { navController.navigate(Dest.TournamentDetail.create(it)) },
                    )
                }
                composable(
                    Dest.TournamentDetail.route,
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) {
                    TournamentDetailScreen(
                        onBack = { navController.popBackStack() },
                        onOpenTeam = { navController.navigate(Dest.TeamDetail.create(it)) },
                        onOpenMatch = { id ->
                            if (id > 0L) navController.navigate(Dest.MatchDetail.create(id))
                        },
                    )
                }
                composable(Dest.Live.route) {
                    LiveScreen(
                        onOpenMatch = { id ->
                            if (id != null && id > 0L) {
                                navController.navigate(Dest.MatchDetail.create(id))
                            }
                        },
                        onOpenTeam = { navController.navigate(Dest.TeamDetail.create(it)) },
                    )
                }
                composable(Dest.News.route) {
                    NewsScreen()
                }
                composable(Dest.Wiki.route) {
                    WikiScreen(
                        onOpenHero = { navController.navigate(Dest.HeroDetail.create(it)) },
                        onOpenTeam = { navController.navigate(Dest.TeamDetail.create(it)) },
                        onOpenPlayer = { navController.navigate(Dest.PlayerDetail.create(it)) },
                    )
                }
                composable(Dest.Settings.route) {
                    SettingsScreen(
                        onOpenFavorites = { navController.navigate(Dest.Favorites.route) },
                    )
                }
                composable(Dest.Favorites.route) {
                    FavoritesScreen(
                        onBack = { navController.popBackStack() },
                        onOpenTeam = { navController.navigate(Dest.TeamDetail.create(it)) },
                        onOpenPlayer = { navController.navigate(Dest.PlayerDetail.create(it)) },
                        onOpenTournament = { navController.navigate(Dest.TournamentDetail.create(it)) },
                        onOpenHero = { navController.navigate(Dest.HeroDetail.create(it)) },
                    )
                }
                composable(
                    Dest.TeamDetail.route,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) {
                    TeamDetailScreen(
                        onBack = { navController.popBackStack() },
                        onOpenPlayer = { navController.navigate(Dest.PlayerDetail.create(it)) },
                        onOpenMatch = { navController.navigate(Dest.MatchDetail.create(it)) },
                        onOpenHero = { navController.navigate(Dest.HeroDetail.create(it)) },
                    )
                }
                composable(
                    Dest.PlayerDetail.route,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) {
                    PlayerDetailScreen(
                        onBack = { navController.popBackStack() },
                        onOpenMatch = { navController.navigate(Dest.MatchDetail.create(it)) },
                        onOpenPlayer = { navController.navigate(Dest.PlayerDetail.create(it)) },
                        onOpenHero = { navController.navigate(Dest.HeroDetail.create(it)) },
                    )
                }
                composable(
                    Dest.MatchDetail.route,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) {
                    MatchDetailScreen(
                        onBack = { navController.popBackStack() },
                        onOpenPlayer = { navController.navigate(Dest.PlayerDetail.create(it)) },
                        onOpenTeam = { navController.navigate(Dest.TeamDetail.create(it)) },
                        onOpenHero = { navController.navigate(Dest.HeroDetail.create(it)) },
                    )
                }
                composable(
                    Dest.HeroDetail.route,
                    arguments = listOf(navArgument("id") { type = NavType.IntType }),
                ) {
                    HeroDetailScreen(onBack = { navController.popBackStack() })
                }
            }
        }
    }
}
