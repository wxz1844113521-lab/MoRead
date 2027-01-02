package com.mozhi.reader.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterScreen
import com.mozhi.reader.feature.reader.CompanionChatScreen
import com.mozhi.reader.feature.reader.ReaderCompanionViewModel
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.feature.reader.ReaderLocateRequest
import com.mozhi.reader.feature.reader.consumeReaderIllustration
import com.mozhi.reader.feature.reader.readerIllustrationRequest
import com.mozhi.reader.feature.reader.requestReaderIllustration
import com.mozhi.reader.feature.reader.requestReaderLocate
import com.mozhi.reader.feature.settings.ImageGenSettingsScreen
import com.mozhi.reader.ui.theme.ReaderAppearanceScope

internal fun NavHostController.openIllustrationCenter(bookId: Long, chapter: Int = -1, section: String = "create") {
    navigate("illustration-center/$bookId/$chapter?section=$section") { launchSingleTop = true }
}

/** 阅读助手：tab=companion 直接落在伴读，tab=illustration 直接落在生图分栏。 */
internal fun NavHostController.openCompanionAssistant(
    bookId: Long,
    tab: String = "companion",
    chapter: Int = -1,
    section: String = "create"
) {
    navigate("companion-chat/$bookId?tab=$tab&chapter=$chapter&section=$section") { launchSingleTop = true }
}

/** 独立「生图设置」页：与具体书籍无关，所有「去配置生图方案」都走这里。 */
internal fun NavHostController.openImageGenSettings() {
    navigate("image-gen-settings") { launchSingleTop = true }
}

internal fun NavHostController.openReaderIllustration(request: ReaderIllustrationRequest) {
    navigate("illustration-center/${request.bookId}/${request.chapterIndex}?section=create")
    currentBackStackEntry?.savedStateHandle?.requestReaderIllustration(request)
}

internal fun NavGraphBuilder.readerIllustrationNavigation(
    navController: NavHostController
) {
    settingsComposable(route = "image-gen-settings", navController = navController) {
        ReaderAppearanceScope {
            ImageGenSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenAiServices = { navController.navigate("ai-services") { launchSingleTop = true } }
            )
        }
    }
    pushComposable(
        route = "illustration-center/{bookId}/{chapter}?section={section}",
        arguments = listOf(
            navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
            navArgument("section") { type = NavType.StringType; defaultValue = "create" }
        )
    ) { entry ->
        val bookId = entry.bookIdOrNull() ?: return@pushComposable
        val chapterIndex = entry.arguments?.getInt("chapter") ?: -1
        val section = entry.arguments?.getString("section")
        val selection by remember(entry) { entry.savedStateHandle.readerIllustrationRequest() }
            .collectAsStateWithLifecycle(initialValue = null)
        ReaderAppearanceScope {
            IllustrationCenterScreen(
                bookId = bookId,
                chapterIndex = chapterIndex,
                initialSection = section,
                incomingSelection = selection,
                onSelectionConsumed = entry.savedStateHandle::consumeReaderIllustration,
                onBack = { navController.popBackStack() },
                onOpenGlobalSettings = { navController.openImageGenSettings() }
            )
        }
    }
}

/** 阅读助手全屏页：支持 tab/chapter/section 深链，内嵌精简 3-Tab 生图中心。 */
internal fun NavGraphBuilder.companionAssistantNavigation(
    navController: NavHostController
) {
    pushComposable(
        route = "companion-chat/{bookId}?tab={tab}&chapter={chapter}&section={section}",
        arguments = listOf(
            navArgument("tab") { type = NavType.StringType; defaultValue = "companion" },
            navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
            navArgument("section") { type = NavType.StringType; defaultValue = "create" }
        )
    ) { entry ->
        val bookId = entry.bookIdOrNull() ?: return@pushComposable
        val tab = entry.arguments?.getString("tab") ?: "companion"
        val chapter = entry.arguments?.getInt("chapter") ?: -1
        val section = entry.arguments?.getString("section") ?: "create"
        // The same reader session survives side-pane -> full-screen navigation.
        // Standalone/deep-linked chat still owns a VM on its own entry.
        val readerEntry = remember(entry, bookId) {
            try {
                navController.getBackStackEntry("reader/$bookId")
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val companionViewModel: ReaderCompanionViewModel = hiltViewModel(readerEntry ?: entry)
        ReaderAppearanceScope {
            CompanionChatScreen(
                bookId = bookId,
                companionViewModel = companionViewModel,
                onBack = { navController.popBackStack() },
                initialTab = tab,
                chapterIndex = chapter,
                illustrationSection = section,
                onOpenGlobalImageSettings = { navController.openImageGenSettings() },
                onLocateInBook = { chapterIndex, start, end, sourceAnchorJson ->
                    navController.previousBackStackEntry?.savedStateHandle?.let { handle ->
                        handle.requestReaderLocate(ReaderLocateRequest(chapterIndex, start, end, sourceAnchorJson))
                    }
                    navController.popBackStack()
                }
            )
        }
    }
}