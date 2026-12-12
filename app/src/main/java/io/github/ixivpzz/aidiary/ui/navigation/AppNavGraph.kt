package io.github.ixivpzz.aidiary.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.ixivpzz.aidiary.di.AppContainer
import io.github.ixivpzz.aidiary.ui.detail.DetailScreen
import io.github.ixivpzz.aidiary.ui.detail.DetailViewModel
import io.github.ixivpzz.aidiary.ui.generate.GenerateScreen
import io.github.ixivpzz.aidiary.ui.generate.GenerateViewModel
import io.github.ixivpzz.aidiary.ui.settings.SettingsScreen
import io.github.ixivpzz.aidiary.ui.settings.SettingsViewModel
import io.github.ixivpzz.aidiary.ui.timeline.TimelineScreen
import io.github.ixivpzz.aidiary.ui.timeline.TimelineViewModel

private const val NAV_FADE_DURATION_MS = 180

object AiDiaryRoutes {
    const val TIMELINE = "timeline"
    const val ARG_DIARY_ID = "diaryId"
    const val GENERATE_PATTERN = "generate?$ARG_DIARY_ID={$ARG_DIARY_ID}"
    const val DETAIL_PATTERN = "detail/{$ARG_DIARY_ID}"
    const val SETTINGS = "settings"

    fun generate(diaryId: String? = null): String = if (diaryId.isNullOrBlank()) {
        "generate"
    } else {
        "generate?$ARG_DIARY_ID=${Uri.encode(diaryId)}"
    }

    fun detail(diaryId: String): String = "detail/${Uri.encode(diaryId)}"
}

@Composable
fun AppNavGraph(container: AppContainer, modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = AiDiaryRoutes.TIMELINE,
        modifier = modifier,
        enterTransition = { fadeIn(animationSpec = tween(NAV_FADE_DURATION_MS)) },
        exitTransition = { fadeOut(animationSpec = tween(NAV_FADE_DURATION_MS)) }
    ) {
        timelineDestination(navController, container)
        generateDestination(navController, container)
        detailDestination(navController, container)
        settingsDestination(navController, container)
    }
}

private fun NavGraphBuilder.timelineDestination(navController: NavHostController, container: AppContainer) {
    composable(route = AiDiaryRoutes.TIMELINE) {
        val viewModel: TimelineViewModel = viewModel(
            factory = remember(container) {
                SimpleViewModelFactory {
                    TimelineViewModel(
                        diaryRepository = container.diaryRepository,
                        settingsRepository = container.settingsRepository
                    )
                }
            }
        )
        TimelineScreen(
            viewModel = viewModel,
            onWriteToday = { navController.navigate(AiDiaryRoutes.generate()) },
            onResumeDraft = { diaryId -> navController.navigate(AiDiaryRoutes.generate(diaryId)) },
            onOpenDetail = { diaryId -> navController.navigate(AiDiaryRoutes.detail(diaryId)) },
            onOpenSettings = { navController.navigate(AiDiaryRoutes.SETTINGS) }
        )
    }
}

private fun NavGraphBuilder.generateDestination(navController: NavHostController, container: AppContainer) {
    composable(
        route = AiDiaryRoutes.GENERATE_PATTERN,
        arguments = listOf(
            navArgument(AiDiaryRoutes.ARG_DIARY_ID) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }
        )
    ) { backStackEntry ->
        val diaryId = backStackEntry.arguments?.getString(AiDiaryRoutes.ARG_DIARY_ID)
        val viewModel: GenerateViewModel = viewModel(
            factory = remember(container, diaryId) {
                SimpleViewModelFactory {
                    GenerateViewModel(
                        initialDiaryId = diaryId,
                        scanPhotosUseCase = container.scanPhotosUseCase,
                        generateDiaryUseCase = container.generateDiaryUseCase,
                        diaryRepository = container.diaryRepository,
                        settingsRepository = container.settingsRepository
                    )
                }
            }
        )
        GenerateScreen(
            viewModel = viewModel,
            onBack = { navController.popBackStack() },
            onOpenSettings = { navController.navigate(AiDiaryRoutes.SETTINGS) },
            onDiaryGenerated = { createdDiaryId ->
                navController.navigate(AiDiaryRoutes.detail(createdDiaryId)) {
                    popUpTo(AiDiaryRoutes.TIMELINE) { inclusive = false }
                }
            }
        )
    }
}

private fun NavGraphBuilder.detailDestination(navController: NavHostController, container: AppContainer) {
    composable(
        route = AiDiaryRoutes.DETAIL_PATTERN,
        arguments = listOf(
            navArgument(AiDiaryRoutes.ARG_DIARY_ID) {
                type = NavType.StringType
            }
        )
    ) { backStackEntry ->
        val diaryId = backStackEntry.arguments?.getString(AiDiaryRoutes.ARG_DIARY_ID).orEmpty()
        val viewModel: DetailViewModel = viewModel(
            factory = remember(container, diaryId) {
                SimpleViewModelFactory {
                    DetailViewModel(
                        diaryId = diaryId,
                        diaryRepository = container.diaryRepository
                    )
                }
            }
        )
        DetailScreen(
            viewModel = viewModel,
            onBack = { navController.popBackStack() },
            onResumeGenerate = { id -> navController.navigate(AiDiaryRoutes.generate(id)) },
            onDeleted = { navController.popBackStack(AiDiaryRoutes.TIMELINE, inclusive = false) }
        )
    }
}

private fun NavGraphBuilder.settingsDestination(navController: NavHostController, container: AppContainer) {
    composable(route = AiDiaryRoutes.SETTINGS) {
        val viewModel: SettingsViewModel = viewModel(
            factory = remember(container) {
                SimpleViewModelFactory {
                    SettingsViewModel(
                        settingsRepository = container.settingsRepository,
                        llmClient = container.llmClient
                    )
                }
            }
        )
        SettingsScreen(
            viewModel = viewModel,
            onBack = { navController.popBackStack() }
        )
    }
}

private class SimpleViewModelFactory<T : ViewModel>(private val creator: () -> T) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
}
