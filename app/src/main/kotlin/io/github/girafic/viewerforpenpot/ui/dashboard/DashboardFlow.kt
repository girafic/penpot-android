package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

// The signed-in screens' routes.

@Serializable
object TeamsRoute

@Serializable
data class TeamRoute(val teamId: String, val name: String, val isDefault: Boolean)

/** The signed-in app: the dashboard and everything pushed over it. */
@Composable
fun DashboardFlow() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = TeamsRoute) {
        composable<TeamsRoute> {
            TeamsScreen(onTeam = { team -> nav.navigate(TeamRoute(team.id, team.name, team.isDefault == true)) })
        }
        composable<TeamRoute> { entry ->
            val route = entry.toRoute<TeamRoute>()
            TeamScreen(route.teamId, route.name, route.isDefault, onBack = { nav.popBackStack() })
        }
    }
}
