package com.ultron.assistant.feature.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ultron.assistant.feature.activity.ActivityRoute
import com.ultron.assistant.feature.chat.ChatRoute
import com.ultron.assistant.feature.devstudio.DeveloperStudioRoute
import com.ultron.assistant.feature.diagnostics.DiagnosticsRoute
import com.ultron.assistant.feature.intelligence.SuperIntelligenceRoute
import com.ultron.assistant.feature.memory.HermesRoute
import com.ultron.assistant.feature.memory.MemoryRoute
import com.ultron.assistant.feature.mcp.McpRoute
import com.ultron.assistant.feature.gallery.GalleryRoute
import com.ultron.assistant.feature.cron.CronRoute
import com.ultron.assistant.feature.localmodels.LocalModelsRoute
import com.ultron.assistant.feature.permissions.PermissionsRoute
import com.ultron.assistant.feature.runs.RunTimelineScreen
import com.ultron.assistant.feature.runs.RunTimelineViewModel
import com.ultron.assistant.feature.onboarding.WalkthroughScreen
import com.ultron.assistant.feature.settings.SettingsRoute

@Composable
fun UltronRoot(
    showWalkthrough: Boolean = false,
    onWalkthroughComplete: () -> Unit = {}
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = if (showWalkthrough) UltronDestination.Walkthrough.route else UltronDestination.Chat.route
    ) {
        composable(UltronDestination.Chat.route) {
            ChatRoute(
                onOpenMemory = { navController.navigate(UltronDestination.Memory.route) },
                onOpenActivity = { navController.navigate(UltronDestination.Activity.route) },
                onOpenPermissions = { navController.navigate(UltronDestination.Permissions.route) },
                onOpenDeveloperStudio = { navController.navigate(UltronDestination.DeveloperStudio.route) },
                onOpenSuperIntelligence = { navController.navigate(UltronDestination.SuperIntelligence.route) },
                onOpenSettings = { navController.navigate(UltronDestination.Settings.route) },
                onOpenRuns = { conversationId ->
                    navController.navigate(UltronDestination.Diagnostics.create(conversationId))
                }
            )
        }

        composable(UltronDestination.Memory.route) {
            MemoryRoute(
                onBack = navController::popBackStack,
                onOpenHermes = { navController.navigate(UltronDestination.Hermes.route) }
            )
        }

        composable(UltronDestination.Hermes.route) {
            HermesRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.Activity.route) {
            ActivityRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.Permissions.route) {
            PermissionsRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.DeveloperStudio.route) {
            DeveloperStudioRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.SuperIntelligence.route) {
            SuperIntelligenceRoute(
                onBack = navController::popBackStack,
                onOpenSettings = { navController.navigate(UltronDestination.Settings.route) },
                onInvestigateInChat = {
                    navController.popBackStack(UltronDestination.Chat.route, inclusive = false)
                }
            )
        }

        composable(UltronDestination.Settings.route) {
            SettingsRoute(
                onBack = navController::popBackStack,
                onOpenMcp = { navController.navigate(UltronDestination.Mcp.route) },
                onOpenGallery = { navController.navigate(UltronDestination.Gallery.route) },
                onOpenCron = { navController.navigate(UltronDestination.Cron.route) },
                onOpenLocalModels = { navController.navigate(UltronDestination.LocalModels.route) }
            )
        }

        composable(UltronDestination.Mcp.route) {
            McpRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.Gallery.route) {
            GalleryRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.Cron.route) {
            CronRoute(onBack = navController::popBackStack)
        }

        composable(UltronDestination.LocalModels.route) {
            LocalModelsRoute(onBack = navController::popBackStack)
        }

        composable(
            route = UltronDestination.Diagnostics.route,
            arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
        ) {
            DiagnosticsRoute(
                onBack = navController::popBackStack,
                onOpenRun = { runId -> navController.navigate(UltronDestination.RunTimeline.create(runId)) }
            )
        }

        composable(
            route = UltronDestination.RunTimeline.route,
            arguments = listOf(navArgument("runId") { type = NavType.StringType })
        ) {
            val viewModel: RunTimelineViewModel = hiltViewModel()
            RunTimelineScreen(
                state = viewModel.state.collectAsStateWithLifecycle().value,
                onBack = navController::popBackStack
            )
        }

        composable(UltronDestination.Walkthrough.route) {
            WalkthroughScreen(
                onBack = { navController.popBackStack() },
                onComplete = onWalkthroughComplete
            )
        }
    }
}
