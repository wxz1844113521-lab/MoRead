package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageStudioVisualTest {
    @get:Rule val compose = createComposeRule()
    private val look = LookSpec("shen-look", "shen", "沈砚", 0,
        "黑色长发，半束，眉目清冷，高而清瘦；墨色斗篷，内着青灰长衫，左腕系一截旧红绳。",
        "1boy, long_hair, black_hair, brown_eyes, tall, slim, black_cloak, grey_robe, red_string")
    private fun ready() = StudioState(bookId = 1, title = "雪夜行", progress = 30, page = StudioPage.GENERATE,
        loading = false, configured = true, backend = "NovelAI", source = "她推开窗，雪落在她的红围巾上，也落在楼下那人的肩头。苏晚低头看了很久，才认出那是三年前送她出城的书生。",
        chapterIndex = 11, people = listOf(BookCharacter("沈砚", emptyList(), sourceName = "shen"), BookCharacter("苏晚", emptyList(), sourceName = "su")),
        looks = listOf(look), selectedCast = listOf("shen", "su"), count = 2,
        capabilities = ImageCapabilities(maxReferences = 3, maxCharacterReferences = 1, perCharacterPrompt = true, seed = true, tags = true, vibe = true, exclusiveCharacterAndStyle = true))

    @OptIn(ExperimentalMaterial3Api::class)
    private fun sheet(dark: Boolean, state: () -> StudioState, actions: StudioActions = StudioActions(), dismiss: () -> Unit = {}) {
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
            MoReadBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                ImageGenerationPanel(state(), actions, Modifier.fillMaxWidth().fillMaxHeight(.9f))
            }
        } }
        compose.waitForIdle()
    }

    @Test fun lightPanelMatchesHierarchyAndKeepsGenerateReachable() {
        var generated = 0
        sheet(false, { ready() }, StudioActions(generate = { generated++ }))
        compose.onNodeWithText("生成 2 张").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText("出场").assertIsDisplayed()
        assertEquals(1, generated)
        screenshot("panel-light")
    }
    @Test fun darkPanelHasReadableControls() { sheet(true, { ready() }); screenshot("panel-dark") }
    @Test fun missingServiceHasAnActionAndNeverEnablesGeneration() {
        sheet(false, { ready().copy(configured = false) })
        compose.onNodeWithText("尚未设置生图服务").assertIsDisplayed()
        compose.onNodeWithText("生成 2 张").assertIsNotEnabled()
        screenshot("no-service")
    }
    @Test fun realSheetEdgesAndProgressRefreshPreservePositionAndAnchor() {
        var state by mutableStateOf(ready())
        var dismissed = 0
        sheet(false, { state }, dismiss = { dismissed++ })
        val header = compose.onNodeWithTag("image-panel-header")
        val list = compose.onNodeWithTag("image-panel-list")
        val top = header.fetchSemanticsNode().boundsInRoot.top
        list.performTouchInput { down(center); moveBy(Offset(0f, 120f)) }
        assertEquals(top, header.fetchSemanticsNode().boundsInRoot.top, .5f)
        list.performTouchInput { up() }
        repeat(4) { list.performTouchInput { swipeUp(durationMillis = 100) } }
        assertEquals(top, header.fetchSemanticsNode().boundsInRoot.top, .5f)
        val anchor = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        compose.runOnIdle { state = state.copy(generatedCount = 1, gallery = emptyList()) }
        assertEquals(anchor, list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(), .01f)
        repeat(5) { list.performTouchInput { swipeDown(durationMillis = 100) } }
        assertEquals(top, header.fetchSemanticsNode().boundsInRoot.top, .5f)
        assertEquals(0, dismissed)
        val root = compose.onAllNodes(isRoot()).fetchSemanticsNodes().maxBy { it.boundsInRoot.height }.boundsInRoot
        val panel = compose.onNodeWithTag("image-generation-panel").fetchSemanticsNode().boundsInRoot
        assertTrue("sheet bottom must meet window bottom: $panel / $root", root.bottom - panel.bottom < 32f)
        screenshot("sheet-boundaries")
        header.performTouchInput { swipe(Offset(centerX, 20f), Offset(centerX, 760f), durationMillis = 400) }
        compose.waitUntil(5000) { dismissed > 0 }
    }
    @Test fun styleCardsAndSaveActionHaveLightThemePreview() = page(ready().copy(page = StudioPage.STYLE), false, "style-light")
    @Test fun diyStartsOnAnIndependentPageAndSavesANewNamedTemplate() {
        var state by mutableStateOf(ready().copy(page = StudioPage.STYLE))
        var saved: ImageStyleTemplateEntity? = null
        val actions = StudioActions(
            newStyle = { state = state.copy(page = StudioPage.STYLE_EDITOR, styleEditorName = "",
                styleEditorDraft = StyleSpec(presetId = "custom", natural = "", tags = "")) },
            styleEditorName = { state = state.copy(styleEditorName = it) },
            styleEditor = { state = state.copy(styleEditorDraft = it) },
            saveStyleEditor = { saved = ImageStyleTemplateEntity("new", state.styleEditorName,
                ImageRecipeCodec.json.encodeToString(StyleSpec.serializer(), state.styleEditorDraft), 1) })
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("new-style-entry"))
        compose.onNodeWithTag("new-style-entry").assertIsDisplayed().performClick()
        compose.onNodeWithTag("new-style-blank").assertIsDisplayed().performClick()
        compose.onNodeWithTag("style-editor-name").assertIsDisplayed()
        compose.onNodeWithText("水彩插画").assertDoesNotExist()
        compose.onNodeWithText("保存预设").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("style-editor-name"))).performTextInput("柔和绘本")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("style-editor-description"))).performTextInput("暖色纸张、柔和线条、低饱和配色")
        screenshot("diy-light")
        compose.onNodeWithText("保存预设").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals("柔和绘本", saved!!.name)
        assertEquals("暖色纸张、柔和线条、低饱和配色", ImageRecipeCodec.json.decodeFromString<StyleSpec>(saved!!.specJson).natural)
    }
    @Test fun savedTemplateHasASeparateEditEntryAndCanStillBeSelected() {
        val style = StyleSpec(presetId = "custom", natural = "warm ink on paper", seed = 42)
        val template = ImageStyleTemplateEntity("template", "暮色水墨 · 我的长篇插图方案", ImageRecipeCodec.json.encodeToString(StyleSpec.serializer(), style), 1)
        var edited: ImageStyleTemplateEntity? = null
        var selected: ImageStyleTemplateEntity? = null
        page(ready().copy(page = StudioPage.STYLE, styleTemplates = listOf(template)), false, "style-with-template",
            StudioActions(editStyle = { edited = it }, applyTemplate = { selected = it }))
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("style-template-template"))
        screenshot("templates-in-grid")
        compose.onNode(hasContentDescription("更多操作") and hasAnyAncestor(hasTestTag("style-template-template"))).performClick()
        compose.onNodeWithText("编辑生图预设").performClick()
        assertEquals(template, edited)
        compose.onNodeWithText(template.name).performClick()
        assertEquals(template, selected)
    }
    @Test fun diyDarkLongTextKeepsSaveReachableAndAdvancedFieldsCollapsed() {
        page(ready().copy(page = StudioPage.STYLE_EDITOR, styleEditorName = "低饱和的雨夜水彩与复古侦探插图方案",
            styleEditorDraft = StyleSpec(presetId = "custom", natural = "雨夜街灯下的水彩纸张质感，安静细腻。".repeat(12))), true, "diy-dark")
        compose.onNodeWithText("保存预设").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("固定随机种子").assertDoesNotExist()
    }
    @Test fun characterLookHasVersioningAndDarkThemePreview() = page(ready().copy(page = StudioPage.LOOK,
        lookDraft = look, looks = listOf(look, look.copy(id = "future", sinceChapter = 80, natural = "未来白发疤痕"))), true, "look-dark")
    @Test fun futureAppearanceNeverRendersInTheLookTimeline() {
        page(ready().copy(page = StudioPage.LOOK, lookDraft = look,
            looks = listOf(look, look.copy(id = "future", sinceChapter = 80, natural = "未来白发疤痕"))), false, "look-light")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("后文还有 1 次变化"))
        compose.onNodeWithText("未来白发疤痕", substring = true).assertDoesNotExist()
        compose.onNodeWithText("保存").assertIsDisplayed()
    }
    @Test @Config(qualifiers = "en-w412dp-h700dp-mdpi")
    fun englishLongSceneCannotCoverFooter() {
        sheet(false, { ready().copy(source = "A long scene beside the snowy window. ".repeat(25)) })
        compose.onNodeWithText("Generate 2 images").assertIsDisplayed()
        screenshot("panel-english-long")
    }
    @Test fun galleryEmptyState() = page(ready().copy(page = StudioPage.GALLERY), false, "gallery-empty")

    /** 工作台根页只保留一个关闭路径；底栏跟随当前页签，不再所有页签都显示「新插图」。 */
    @Test fun workbenchBottomBarFollowsTheSelectedTab() {
        var state by mutableStateOf(ready().copy(page = StudioPage.GALLERY, workbenchTab = WorkbenchTab.WORKS))
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, StudioActions()) }
        } }
        compose.waitForIdle()
        compose.onNodeWithText("新插图").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").assertDoesNotExist()

        compose.runOnIdle {
            state = state.copy(workbenchTab = WorkbenchTab.STYLES,
                style = StyleSpec(presetId = "watercolor", natural = "watercolor"),
                styleDraft = StyleSpec(presetId = "ink", natural = "ink"))
        }
        compose.onNodeWithText("新插图").assertDoesNotExist()
        compose.onNodeWithText("试一张").assertIsDisplayed()
        compose.onNodeWithText("使用此画风").assertIsDisplayed()
        screenshot("workbench-styles")
    }

    /** 素材页保留管理入口；词库页不再重复一套同样的按钮。 */
    @Test fun materialsOwnLibraryHubsAndStandaloneLexiconKeepsCustomEntry() {
        var state by mutableStateOf(ready().copy(page = StudioPage.GALLERY, workbenchTab = WorkbenchTab.MATERIALS))
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, StudioActions()) }
        } }
        compose.waitForIdle()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("open-macro-rules"))
        compose.onNodeWithTag("open-macro-rules").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("open-prompt-channels"))
        compose.onNodeWithTag("open-prompt-channels").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("open-custom-lexicon"))
        compose.onNodeWithTag("open-custom-lexicon").assertIsDisplayed()

        compose.runOnIdle { state = state.copy(page = StudioPage.LEXICON) }
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("lexicon-install-builtin"))
        compose.onNodeWithTag("lexicon-open-macros").assertDoesNotExist()
        compose.onNodeWithTag("lexicon-open-channels").assertDoesNotExist()
        compose.onNodeWithTag("lexicon-open-custom").assertExists()
    }

    /** 作品页必须真正驱动搜索、收藏和批量选择，而不是只展示一张静态网格。 */
    @Test fun workbenchGalleryFiltersFavoritesAndSelectsForBatch() {
        fun image(name: String, color: Int) = File(RuntimeEnvironment.getApplication().cacheDir, name).also { file ->
            val bitmap = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(color)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val gallery = listOf(
            IllustrationEntity(id = 11, bookId = 1, chapterIndex = 0, charOffset = 5,
                sourceText = "沈砚撑伞走进雪里。", prompt = "snowy gate, ink wash",
                imagePath = image("workbench-11.png", android.graphics.Color.rgb(54, 72, 94)).path,
                recipeJson = ImageRecipe(backend = "NovelAI").encode(), favorite = true, createdAt = 300),
            IllustrationEntity(id = 12, bookId = 1, chapterIndex = 1, charOffset = 80,
                sourceText = "苏晚回头看向城门。", prompt = "sunlit courtyard",
                imagePath = image("workbench-12.png", android.graphics.Color.rgb(150, 92, 64)).path,
                recipeJson = ImageRecipe(backend = "OpenAI").encode(), createdAt = 200),
            IllustrationEntity(id = 13, bookId = 1, chapterIndex = 2, charOffset = 12,
                sourceText = "灯笼在风里摇晃。", prompt = "night market",
                imagePath = image("workbench-13.png", android.graphics.Color.rgb(92, 70, 112)).path,
                recipeJson = ImageRecipe(backend = "NovelAI").encode(), createdAt = 100)
        )
        var state by mutableStateOf(ready().copy(page = StudioPage.GALLERY, gallery = gallery))
        val actions = StudioActions(
            galleryQuery = { value -> state = state.copy(galleryQuery = value) },
            galleryFilter = { value -> state = state.copy(galleryFilter = value) },
            gallerySort = { value -> state = state.copy(gallerySort = value) },
            galleryChapter = { value -> state = state.copy(galleryChapterFilter = value) },
            galleryBackend = { value -> state = state.copy(galleryBackendFilter = value) },
            toggleBatch = { state = state.copy(batchMode = !state.batchMode,
                selectedIllustrations = if (state.batchMode) emptySet() else state.selectedIllustrations) },
            toggleIllustration = { id ->
                val selected = if (id in state.selectedIllustrations) state.selectedIllustrations - id
                else state.selectedIllustrations + id
                state = state.copy(batchMode = true, selectedIllustrations = selected)
            },
            selectAllIllustrations = {
                state = state.copy(batchMode = true, selectedIllustrations = gallery.map { it.id }.toSet())
            },
            favoriteIllustration = { item ->
                state = state.copy(gallery = state.gallery.map {
                    if (it.id == item.id) it.copy(favorite = !it.favorite) else it
                })
            })
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.waitForIdle()
        compose.onNodeWithText("本书资料").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("workbench-tile-11"))
        compose.onNodeWithTag("workbench-tile-11").assertExists()
        compose.onNodeWithTag("workbench-tile-12").assertExists()

        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("workbench-search"))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("workbench-search")))
            .performTextReplacement("苏晚")
        compose.onNodeWithTag("workbench-tile-12").assertExists()
        compose.onNodeWithTag("workbench-tile-11").assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("workbench-search")))
            .performTextReplacement("")

        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("收藏 1"))
        compose.onNodeWithText("收藏 1").performClick()
        compose.onNodeWithTag("workbench-tile-11").assertExists()
        compose.onNodeWithTag("workbench-tile-12").assertDoesNotExist()
        compose.onNodeWithTag("workbench-favorite-11").performClick()
        assertFalse(state.gallery.first { it.id == 11L }.favorite)
        compose.onNodeWithText("全部 3").performClick()

        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("workbench-backend-filter"))
        compose.onNodeWithTag("workbench-backend-filter").assertIsDisplayed().performClick()
        compose.onNodeWithText("OpenAI").performClick()
        assertEquals("OpenAI", state.galleryBackendFilter)
        compose.onNodeWithTag("workbench-tile-12").assertExists()
        compose.onNodeWithTag("workbench-tile-11").assertDoesNotExist()
        compose.onNodeWithTag("workbench-backend-filter").performClick()
        compose.onNodeWithText("全部服务").performClick()
        assertEquals(null, state.galleryBackendFilter)

        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("workbench-batch"))
        compose.onNodeWithTag("workbench-batch").performClick()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("workbench-tile-11"))
        compose.onNodeWithTag("workbench-tile-11").performClick()
        assertTrue(11L in state.selectedIllustrations)
        compose.onNodeWithText("已选 1 张").assertIsDisplayed()
        screenshot("workbench-gallery")
    }

    /** 点击作品先看详情；只有“调整后重绘”才把记录交给原有生成面板。 */
    @Test fun workbenchOpensLightboxBeforeDetailsAndRedrawRequiresExplicitAction() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "workbench-detail.png")
        val bitmap = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(android.graphics.Color.rgb(62, 82, 96))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val result = IllustrationEntity(id = 21, bookId = 1, chapterIndex = 4, charOffset = 120,
            sourceText = "沈砚站在雪里，旧红绳被风吹起。", prompt = "ink wash, snowy gate, final prompt",
            imagePath = file.path, pixelWidth = 240, pixelHeight = 180, createdAt = 1_700_000_000_000,
            recipeJson = ImageRecipe(backend = "NovelAI", seed = 42, size = "832x1216",
                style = StyleSpec(presetId = "ink", negative = "text, watermark"),
                cast = listOf(look), promptOverride = "ink wash, snowy gate, final prompt").encode())
        var state by mutableStateOf(ready().copy(page = StudioPage.GALLERY, gallery = listOf(result)))
        var closed = 0
        var adjusted: IllustrationEntity? = null
        var viewed: IllustrationEntity? = null
        val actions = StudioActions(
            openLightbox = { selected -> viewed = selected },
            openDetail = { selected -> state = state.copy(workbenchDetail = selected) },
            closeDetail = { state = state.copy(workbenchDetail = null); closed++ },
            openResult = { selected -> adjusted = selected })
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.waitForIdle()

        compose.onNodeWithTag("workbench-tile-21").assertIsDisplayed().performClick()
        assertEquals(21L, viewed?.id)
        assertNull(adjusted)
        compose.runOnIdle { actions.openDetail(viewed!!) }
        compose.onNodeWithTag("workbench-detail").assertExists()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("查看原图、原文、提示词和生成资料。"))
        compose.onNodeWithText("查看原图、原文、提示词和生成资料。").assertIsDisplayed()
        compose.onNodeWithText("沈砚站在雪里，旧红绳被风吹起。").assertExists()
        compose.onNodeWithText("ink wash, snowy gate, final prompt").assertExists()
        compose.onNodeWithText("text, watermark").assertExists()
        assertEquals(null, adjusted)
        screenshot("workbench-detail")

        compose.onNodeWithTag("workbench-detail-close").performClick()
        assertEquals(1, closed)
        compose.onNodeWithTag("workbench-tile-21").assertIsDisplayed()
        compose.onNodeWithTag("workbench-tile-21").performClick()
        compose.runOnIdle { actions.openDetail(viewed!!) }
        compose.onNodeWithTag("secondary-page-list")
            .performScrollToNode(hasTestTag("workbench-detail-adjust"))
        compose.onNodeWithTag("workbench-detail-adjust").assertIsDisplayed().performClick()
        assertEquals(21L, adjusted?.id)
    }

    /** 两个清理入口必须在确认后分别传递“仅未收藏”和“全部”。 */
    @Test fun workbenchCleanupDialogPassesTheChosenScope() {
        val gallery = listOf(
            IllustrationEntity(id = 31, bookId = 1, prompt = "favorite", imagePath = "missing-31.png",
                favorite = true, createdAt = 1),
            IllustrationEntity(id = 32, bookId = 1, prompt = "plain", imagePath = "missing-32.png",
                createdAt = 2),
            IllustrationEntity(id = 33, bookId = 1, prompt = "plain too", imagePath = "missing-33.png",
                createdAt = 3)
        )
        var requested: Boolean? = null
        val state = ready().copy(page = StudioPage.GALLERY, gallery = gallery)
        val actions = StudioActions(cleanupIllustrations = { requested = it })
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.waitForIdle()
        compose.onNodeWithTag("secondary-page-list")
            .performScrollToNode(hasTestTag("workbench-cleanup-unfavorited"))
        compose.onNodeWithTag("workbench-cleanup-unfavorited").assertIsDisplayed().performClick()
        compose.onNodeWithText("清理未收藏作品？").assertIsDisplayed()
        compose.onNodeWithTag("workbench-cleanup-confirm").performClick()
        assertEquals(true, requested)

        compose.onNodeWithTag("workbench-cleanup-all").performClick()
        compose.onNodeWithText("清理全部作品？").assertIsDisplayed()
        compose.onNodeWithTag("workbench-cleanup-confirm").performClick()
        assertEquals(false, requested)
        screenshot("workbench-cleanup")
    }

    @Test fun peopleListShowsReferenceStatus() = page(ready().copy(page = StudioPage.PEOPLE), false, "people")
    @Test fun styleGridDark() = page(ready().copy(page = StudioPage.STYLE), true, "style-dark")
    @Test fun resultPanelOffersRerollAdjustAndKeep() {
        sheet(false, { ready().copy(count = 2, candidates = listOf(
            com.mozhi.reader.core.database.entity.IllustrationEntity(bookId = 1, prompt = "scene", imagePath = "missing.png", createdAt = 0))) })
        compose.onNodeWithText("收入插图廊").assertIsDisplayed()
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasText("同配方重来"))
        compose.onNodeWithText("同配方重来").assertIsDisplayed()
        screenshot("panel-result")
    }
    /** 选段模式：点一段就整段选中，再点取消；多段按原文顺序拼接。 */
    @Test fun segmentModeSelectsWholeParagraphsAndKeepsOrder() {
        val body = "雪停之后，城门开了一条缝。\n\n沈砚把伞递给她，什么也没说。\n\n苏晚低头看着伞柄上的旧痕。"
        val spans = StudioSegmentSelection.paragraphs(body)
        var state by mutableStateOf(ready().copy(selectMode = StudioSelectMode.SEGMENT,
            chapterBody = body, paragraphs = spans))
        val actions = StudioActions(
            selectMode = { state = state.copy(selectMode = it) },
            toggleParagraph = { index ->
                val selected = if (index in state.selectedParagraphs) state.selectedParagraphs - index
                else state.selectedParagraphs + index
                state = state.copy(selectedParagraphs = selected,
                    source = StudioSegmentSelection.assemble(body, spans, selected))
            },
            clearParagraphs = { state = state.copy(selectedParagraphs = emptySet(), source = "") })
        sheet(false, { state }, actions)
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasTestTag("segment-0"))
        compose.onNodeWithTag("segment-0").assertIsDisplayed().performClick()
        compose.onNodeWithTag("segment-2").performClick()
        compose.onNodeWithTag("segment-1").performClick()
        assertEquals(setOf(0, 1, 2), state.selectedParagraphs)
        assertEquals("雪停之后，城门开了一条缝。\n沈砚把伞递给她，什么也没说。\n苏晚低头看着伞柄上的旧痕。", state.source)
        compose.onNodeWithText("已选 3 段").assertIsDisplayed()
        compose.onNodeWithTag("segment-1").performClick()
        assertEquals(setOf(0, 2), state.selectedParagraphs)
        assertEquals("雪停之后，城门开了一条缝。\n苏晚低头看着伞柄上的旧痕。", state.source)
        screenshot("panel-segment")
        compose.onNodeWithText("清空选区").performClick()
        assertTrue(state.selectedParagraphs.isEmpty())
        assertEquals("", state.source)
    }

    /** 正向/负向编辑必须直接写回状态，不能只是展示。 */
    @Test fun advancedPromptFieldsFeedEditedTextBack() {
        var positive = "自动生成的正向提示词"
        var negative = "低质量"
        var state by mutableStateOf(ready().copy(promptEditMode = PromptEditMode.EXACT,
            promptOverride = positive, negativeOverride = negative))
        val actions = StudioActions(
            prompt = { positive = it; state = state.copy(promptOverride = it, promptDirty = it.isNotBlank()) },
            negative = { negative = it; state = state.copy(negativeOverride = it, negativeDirty = it.isNotBlank()) })
        sheet(false, { state }, actions)
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasText("高级"))
        compose.onNodeWithText("高级").performClick()
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasTestTag("prompt-positive"))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("prompt-positive")))
            .performTextReplacement("雨夜城门，青灰长衫，水墨")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("prompt-negative")))
            .performTextReplacement("多余人物，文字")
        assertEquals("雨夜城门，青灰长衫，水墨", positive)
        assertEquals("多余人物，文字", negative)
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasText("已手动修改，生成时会使用当前内容"))
        compose.onNodeWithText("已手动修改，生成时会使用当前内容").assertIsDisplayed()
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasText("重新生成提示词"))
        compose.onNodeWithText("重新生成提示词").assertIsDisplayed()
        compose.onNodeWithText("编排镜头与提示词").assertDoesNotExist()
        screenshot("panel-prompt-editor")
    }

    /** 场景补充不关闭画风/人物拼装；最终接管则明确显示会关闭自动拼装。 */
    @Test fun promptModesExposeAutomaticAndExactEditingBoundaries() {
        val recipe = ImageRecipe(
            backend = "NovelAI",
            style = StyleSpec(natural = "soft ink wash, snowy night", tags = "ink_wash, snowy_night"),
            cast = listOf(look),
            shot = ShotSpec(action = "沈砚撑伞站在城门下，苏晚从灯影里回头",
                setting = "雪夜城门", composition = "中景，两人前后错位", lighting = "冷月与暖灯对打")
        )
        var state by mutableStateOf(ready().copy(
            recipe = recipe,
            promptEditMode = PromptEditMode.SCENE,
            sceneDirection = "保留两人完整身形，衣摆和伞沿有积雪",
            sceneDirty = true
        ))
        sheet(false, { state })
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasText("高级"))
        compose.onNodeWithText("高级").performClick()
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasTestTag("assembled-prompt-preview"))
        compose.onNodeWithText("场景微调").assertIsDisplayed()
        compose.onNodeWithText("当前自动组装预览").assertIsDisplayed()
        compose.onNodeWithText("沈砚撑伞站在城门下", substring = true).assertIsDisplayed()
        screenshot("prompt-mode-scene")

        compose.runOnIdle {
            state = state.copy(
                promptEditMode = PromptEditMode.EXACT,
                promptOverride = "masterpiece, 1boy, 1girl, snowy gate, full bodies, ink wash",
                promptDirty = true
            )
        }
        compose.onNodeWithTag("image-panel-list").performScrollToNode(hasTestTag("prompt-positive"))
        compose.onNodeWithText("最终接管").assertIsDisplayed()
        compose.onNodeWithText("自动画风与人物拼装将被关闭", substring = true).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("full bodies", substring = true))
            .assertExists()
        screenshot("prompt-mode-exact")
    }

    /** 手改后重新生成必须先确认，保留与采用是两条明确路径。 */
    @Test fun regenerateConfirmOffersKeepAndAdopt() {
        var adopted: Boolean? = null
        var dismissed = 0
        val state = ready().copy(promptDirty = true, regenerateConfirm = true)
        sheet(false, { state }, StudioActions(confirmRegenerate = { adopted = it },
            dismissRegenerateConfirm = { dismissed++ }))
        compose.onNodeWithText("重新生成会覆盖手改内容").assertIsDisplayed()
        compose.onNodeWithText("保留当前内容").assertIsDisplayed().performClick()
        assertEquals(false, adopted)
        compose.onNodeWithText("重新生成会覆盖手改内容").assertIsDisplayed()
        compose.onNodeWithText("采用新内容").performClick()
        assertEquals(true, adopted)
        assertEquals(0, dismissed)
        screenshot("panel-regenerate-confirm")
    }

    @Test fun promptLibraryShowsCardsAndFilters() {
        val prompts = listOf(
            com.mozhi.reader.core.database.entity.ImagePromptEntity(id = "a", bookId = 1, title = "雪夜",
                positive = "snowy gate, ink wash", negative = "text", kind = "FAVORITE", useCount = 3,
                createdAt = 1, updatedAt = 1),
            com.mozhi.reader.core.database.entity.ImagePromptEntity(id = "b", bookId = 1, title = "旧城",
                positive = "old city at dusk", kind = "HISTORY", createdAt = 1, updatedAt = 1))
        page(ready().copy(page = StudioPage.PROMPTS, promptLibrary = prompts), false, "prompts")
        compose.onNodeWithText("snowy gate, ink wash").assertIsDisplayed()
        compose.onNodeWithText("使用 3 次").assertIsDisplayed()
        compose.onNodeWithTag("prompt-card-a").assertIsDisplayed()
        compose.onAllNodesWithText("收藏").onFirst().assertIsDisplayed()
    }

    /** 提示词编辑必须真的写回一条记录，并支持关联本书作品。 */
    @Test fun promptEditorSavesEditedTextAndLinkedImage() {
        val prompt = com.mozhi.reader.core.database.entity.ImagePromptEntity(id = "a", bookId = 1,
            title = "雪夜", positive = "snowy gate", negative = "text", kind = "CUSTOM",
            createdAt = 1, updatedAt = 1)
        var saved: com.mozhi.reader.core.database.entity.ImagePromptEntity? = null
        var closed = 0
        val gallery = listOf(IllustrationEntity(id = 7, bookId = 1, prompt = "scene",
            imagePath = "/tmp/missing.png", createdAt = 1))
        var state by mutableStateOf(ready().copy(page = StudioPage.PROMPTS,
            promptLibrary = listOf(prompt), promptDraft = prompt, gallery = gallery))
        val actions = StudioActions(
            promptDraft = { state = state.copy(promptDraft = it) },
            savePromptDraft = { saved = state.promptDraft },
            closePromptEditor = { closed++ },
            editPrompt = { state = state.copy(promptDraft = it) })
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.waitForIdle()
        compose.onNodeWithText("编辑提示词").assertIsDisplayed()
        compose.onNodeWithText("正向提示词").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("snowy gate"))
            .performTextReplacement("snowy gate, red scarf")
        assertEquals("snowy gate, red scarf", state.promptDraft?.positive)
        compose.onNodeWithTag("prompt-save").performScrollTo().performClick()
        assertEquals("snowy gate, red scarf", saved?.positive)
        assertEquals(0, closed)
        screenshot("prompt-editor")
    }
    private fun page(state: StudioState, dark: Boolean, name: String, actions: StudioActions = StudioActions()) {
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
            MoReadPageDialog({}) { ImageStudioPage(state, actions) }
        } }
        compose.waitForIdle()
        when (state.page) {
            StudioPage.STYLE -> compose.onNodeWithText("试一张").assertIsDisplayed()
            StudioPage.STYLE_EDITOR -> compose.onNodeWithText("保存预设").assertIsDisplayed()
            StudioPage.LOOK -> compose.onNodeWithText("保存").assertIsDisplayed()
            else -> Unit
        }
        screenshot(name)
    }
    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/image-consistency-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
