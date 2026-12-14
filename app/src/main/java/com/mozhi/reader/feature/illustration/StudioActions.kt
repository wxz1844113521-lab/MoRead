package com.mozhi.reader.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.IllustrationQueueEntity
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.core.database.entity.ImagePromptEntity
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import com.mozhi.reader.ui.theme.sectionCardColor
import com.mozhi.reader.ui.theme.sectionHairline
import java.io.File

internal data class StudioActions(
    val imagePurpose: (com.mozhi.reader.core.media.ImagePurpose) -> Unit = {}, val nsfw: (Boolean) -> Unit = {},
    val applyScheme: (ImageSchemeSelection) -> Unit = {},
    val setCategoryModel: (com.mozhi.reader.core.media.ImageModelCategory, String?) -> Unit = { _, _ -> },
    val page: (StudioPage) -> Unit = {}, val back: () -> Unit = {}, val close: () -> Unit = {},
    val style: (StyleSpec) -> Unit = {}, val openStyle: () -> Unit = {}, val saveStyle: () -> Unit = {},
    val openLook: (String) -> Unit = {}, val look: (LookSpec) -> Unit = {}, val saveLook: () -> Unit = {}, val newVersion: (Int) -> Unit = {},
    val upload: (Boolean) -> Unit = {}, val portrait: () -> Unit = {},
    val source: (String) -> Unit = {}, val cast: (String) -> Unit = {}, val count: (Int) -> Unit = {},
    val size: (Int) -> Unit = {}, val references: (Boolean) -> Unit = {}, val prompt: (String) -> Unit = {},
    val promptEditMode: (PromptEditMode) -> Unit = {}, val sceneDirection: (String) -> Unit = {},
    val chinesePrompt: (String) -> Unit = {}, val composeChinesePrompt: () -> Unit = {}, val translateEnglishPrompt: () -> Unit = {},
    val prepare: () -> Unit = {}, val generate: (Boolean) -> Unit = {}, val keep: () -> Unit = {},
    val editStrength: (Float) -> Unit = {}, val taskInstruction: (String) -> Unit = {},
    val revisionAdvice: (String) -> Unit = {}, val revisePrompt: () -> Unit = {},
    val editFromImage: () -> Unit = {}, val editMode: (Boolean) -> Unit = {}, val openZoom: (String) -> Unit = {}, val closeZoom: () -> Unit = {},
    val retryGenerationSlot: (Int) -> Unit = {},
    val generateCurrentScheme: () -> Unit = {},
    val select: (Int) -> Unit = {}, val adjust: () -> Unit = {}, val openResult: (IllustrationEntity) -> Unit = {},
    val newGeneration: () -> Unit = {}, val cancel: () -> Unit = {}, val settings: () -> Unit = {},
    val asStyle: () -> Unit = {}, val asLook: (String) -> Unit = {}, val asCover: (String) -> Unit = {},
    val asAvatar: (String, Long) -> Unit = { _, _ -> }, val delete: (IllustrationEntity) -> Unit = {},
    val planQueue: (Int, Int) -> Unit = { _, _ -> }, val startQueue: () -> Unit = {}, val trialQueue: () -> Unit = {},
    val pauseQueue: () -> Unit = {}, val resumeResetQueueGuard: () -> Unit = {},
    val retry: (IllustrationQueueEntity) -> Unit = {}, val retryFailedQueue: () -> Unit = {},
    val openFullStudio: () -> Unit = {}, val restoreInterruptedTask: () -> Unit = {}, val dismissInterruptedTask: () -> Unit = {},
    val removeQueuePreview: (String) -> Unit = {}, val removeQueue: (IllustrationQueueEntity) -> Unit = {},
    val queueRecipe: (String, ImageRecipe) -> Unit = { _, _ -> },
    val evidence: (LookAttribute) -> Unit = {}, val sample: () -> Unit = {},
    val extractAppearance: () -> Unit = {}, val translateAppearance: () -> Unit = {},
    val builtinStyle: (String, String) -> Unit = { _, _ -> },
    val hideBuiltin: (String) -> Unit = {}, val restoreBuiltin: (String) -> Unit = {},
    val newStyle: () -> Unit = {}, val copyStyle: () -> Unit = {}, val editStyle: (ImageStyleTemplateEntity) -> Unit = {},
    val styleEditor: (StyleSpec) -> Unit = {}, val styleEditorName: (String) -> Unit = {},
    val importLegacyPlannerRules: (String) -> Unit = {}, val saveStyleEditor: () -> Unit = {},
    val applyTemplate: (ImageStyleTemplateEntity) -> Unit = {}, val deleteTemplate: (String) -> Unit = {},
    val negative: (String) -> Unit = {}, val selectMode: (StudioSelectMode) -> Unit = {},
    val toggleParagraph: (Int) -> Unit = {}, val clearParagraphs: () -> Unit = {},
    val regeneratePrompt: () -> Unit = {}, val confirmRegenerate: (Boolean) -> Unit = {},
    val dismissRegenerateConfirm: () -> Unit = {}, val savePrompt: (Boolean) -> Unit = {},
    val usePrompt: (ImagePromptEntity) -> Unit = {}, val deletePrompt: (ImagePromptEntity) -> Unit = {},
    val promptQuery: (String) -> Unit = {}, val promptFilter: (String) -> Unit = {},
    val newPrompt: () -> Unit = {}, val editPrompt: (ImagePromptEntity) -> Unit = {},
    val promptDraft: (ImagePromptEntity) -> Unit = {}, val savePromptDraft: () -> Unit = {},
    val closePromptEditor: () -> Unit = {},
    val materialQuery: (String) -> Unit = {}, val materialCategory: (String) -> Unit = {},
    val clearMaterialNotice: () -> Unit = {}, val newMaterial: () -> Unit = {},
    val editMaterial: (com.mozhi.reader.core.database.entity.StudioMaterialEntity) -> Unit = {},
    val materialDraft: (com.mozhi.reader.core.database.entity.StudioMaterialEntity) -> Unit = {},
    val saveMaterialDraft: () -> Unit = {},
    val deleteMaterial: (com.mozhi.reader.core.database.entity.StudioMaterialEntity) -> Unit = {},
    val toggleMaterialFavorite: (com.mozhi.reader.core.database.entity.StudioMaterialEntity) -> Unit = {},
    val applyMaterial: (com.mozhi.reader.core.database.entity.StudioMaterialEntity) -> Unit = {},
    val importMaterialImage: (android.net.Uri) -> Unit = {},
    val removeMaterialImage: (String) -> Unit = {},
    val extractArchives: () -> Unit = {},
    val clearArchiveCandidates: () -> Unit = {},
    val mergeArchive: (com.mozhi.reader.core.media.MaterialArchiveExtractor.Archive,
        com.mozhi.reader.core.media.ArchiveMergeStrategy) -> Unit = { _, _ -> },
    val openLexicon: () -> Unit = {}, val lexiconQuery: (String) -> Unit = {},
    val clearLexiconNotice: () -> Unit = {}, val importLexicons: (List<android.net.Uri>) -> Unit = {},
    val toggleLexiconPack: (com.mozhi.reader.core.database.entity.StudioLexiconPackEntity) -> Unit = {},
    val deleteLexiconPack: (com.mozhi.reader.core.database.entity.StudioLexiconPackEntity) -> Unit = {},
    val insertTag: (String) -> Unit = {},
    val installBuiltinLexicons: () -> Unit = {},
    val openMacroRules: () -> Unit = {}, val macroQuery: (String) -> Unit = {},
    val editMacroRule: (com.mozhi.reader.core.database.entity.StudioMacroRuleEntity?) -> Unit = {},
    val macroDraft: (com.mozhi.reader.core.database.entity.StudioMacroRuleEntity) -> Unit = {},
    val toggleMacroDraftPart: (String) -> Unit = {}, val saveMacroDraft: () -> Unit = {},
    val deleteMacroRule: (com.mozhi.reader.core.database.entity.StudioMacroRuleEntity) -> Unit = {},
    val restoreDefaultMacros: () -> Unit = {},
    val openPromptChannels: () -> Unit = {}, val channelQuery: (String) -> Unit = {},
    val editPromptChannel: (com.mozhi.reader.core.database.entity.StudioPromptChannelEntity?) -> Unit = {},
    val channelDraft: (com.mozhi.reader.core.database.entity.StudioPromptChannelEntity) -> Unit = {},
    val saveChannelDraft: () -> Unit = {},
    val togglePromptChannel: (com.mozhi.reader.core.database.entity.StudioPromptChannelEntity) -> Unit = {},
    val deletePromptChannel: (com.mozhi.reader.core.database.entity.StudioPromptChannelEntity) -> Unit = {},
    val restoreDefaultChannels: () -> Unit = {},
    val openCustomLexicon: () -> Unit = {}, val customEntryQuery: (String) -> Unit = {},
    val editCustomEntry: (com.mozhi.reader.core.database.entity.StudioLexiconEntryEntity?) -> Unit = {},
    val customEntryDraft: (CustomLexiconDraft) -> Unit = {},
    val saveCustomEntry: () -> Unit = {},
    val deleteCustomEntry: (com.mozhi.reader.core.database.entity.StudioLexiconEntryEntity) -> Unit = {},
    val clearLibraryNotice: () -> Unit = {},
    val storageQuality: (com.mozhi.reader.core.media.ImageStorageQuality) -> Unit = {},
    val storageWriteParameters: (Boolean) -> Unit = {},
    val clearStorageNotice: () -> Unit = {},
    val openPrompts: () -> Unit = {},
    val workbenchTab: (WorkbenchTab) -> Unit = {}, val galleryQuery: (String) -> Unit = {},
    val galleryFilter: (WorkbenchFilter) -> Unit = {}, val gallerySort: (WorkbenchSort) -> Unit = {},
    val galleryChapter: (Int?) -> Unit = {}, val galleryBackend: (String?) -> Unit = {},
    val toggleBatch: () -> Unit = {},
    val toggleIllustration: (Long) -> Unit = {}, val selectAllIllustrations: () -> Unit = {},
    val clearIllustrationSelection: () -> Unit = {}, val favoriteIllustration: (IllustrationEntity) -> Unit = {},
    val deleteIllustrations: () -> Unit = {},
    val openDetail: (IllustrationEntity) -> Unit = {},
    val closeDetail: () -> Unit = {},
    val deleteDetail: (IllustrationEntity) -> Unit = {},
    val openLightbox: (IllustrationEntity) -> Unit = {},
    val closeLightbox: () -> Unit = {},
    val lightboxSelect: (IllustrationEntity) -> Unit = {},
    val cleanupIllustrations: (Boolean) -> Unit = {},
    val clearWorkbenchNotice: () -> Unit = {},
    val importPresetBundle: (android.net.Uri) -> Unit = {},
    val exportPresetBundle: suspend () -> String = { "" },
    val exportPresetDone: () -> Unit = {},
    val exportPresetFailed: (String) -> Unit = {},
    val clearPresetNotice: () -> Unit = {},
    val installBuiltinPreset: (String) -> Unit = {},
    val openWorkshop: () -> Unit = {},
    val openWorkbench: (() -> Unit)? = null,
    val dismissStudio: () -> Unit = close
)


