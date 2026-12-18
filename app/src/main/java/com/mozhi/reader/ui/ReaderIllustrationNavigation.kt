package com.mozhi.reader.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterScreen
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.feature.reader.consumeReaderIllustration
import com.mozhi.reader.feature.reader.readerIllustrationRequest
import com.mozhi.reader.feature.reader.requestReaderIllustration
import com.mozhi.reader.feature.settings.ImageGenSettingsScreen
import com.mozhi.reader.ui.theme.ReaderAppearanceScope

internal fun NavHostController.openIllustrationCenter(bookId: Long, chapter: Int = -1, section: String = "create") {
    navigate("illustration-center/$bookId/$chapter?section=$section") { launchSingleTop = true }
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
    pushComposable(route = "image-gen-settings") {
        ReaderAppearanceScope {
            ImageGenSettingsScreen(onBack = { navController.popBackStack() })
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