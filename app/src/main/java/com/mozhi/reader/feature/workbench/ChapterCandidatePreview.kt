package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.ChapterCharacterChange
import com.mozhi.reader.ai.novel.chapterCharacterProposals
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.ui.components.MoReadPageDialog

@Composable
internal fun ChapterCandidatePreview(
    task: NovelWorkbenchTaskEntity, result: NovelMarkResult, existing: List<NovelWorkbenchCharacterEntity>,
    previous: NovelMarkResult?, paragraphs: List<NovelChapterParagraph>,
    hasPortrait: (String) -> Boolean, busy: Boolean,
    onDismiss: () -> Unit, onEdit: () -> Unit,
    onConfirm: (List<ChapterCharacterChange>) -> Unit, onOpenLibrary: (String) -> Unit
) {
    val proposals = remember(result, existing) { chapterCharacterProposals(result, existing) }
    val accepted = remember(task.id, task.candidateJson, existing) { mutableStateMapOf<String, Pair<Boolean, Boolean>>().apply {
        proposals.mapNotNull { it.existing }.forEach { put(it.characterKey, false to false) }
    } }
    var tab by rememberSaveable(task.id) { mutableIntStateOf(0) }
    MoReadPageDialog(onDismiss) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp).testTag("chapter-candidate-preview")) {
            Text(stringResource(R.string.wb_flow_preview), style = MaterialTheme.typography.titleLarge)
            Text(task.label, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.wb_flow_preview_hint), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth()) {
                listOf(R.string.wb_flow_dialogues, R.string.wb_flow_characters, R.string.wb_flow_scenes, R.string.wb_flow_changes).forEachIndexed { index, label ->
                    TextButton(onClick = { tab = index }, modifier = Modifier.weight(1f).testTag("chapter-preview-tab-$index")) {
                        Text(stringResource(label), color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            key(tab) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("chapter-preview-content"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (tab) {
                        0 -> {
                            if (result.lines.isEmpty()) item { Text(stringResource(R.string.wb_no_entries)) }
                            result.lines.toSortedMap().forEach { (number, quotes) -> item("line-$number") {
                                WorkbenchSectionCard {
                                    Text(stringResource(R.string.wb_paragraph, number))
                                    Text(quotes.joinToString(" · ") { it?.let { q -> listOf(q.who, q.face).filter(String::isNotBlank).joinToString(" / ") } ?: "—" })
                                    PreviewSource(number, paragraphs)
                                }
                            } }
                        }
                        1 -> {
                            if (result.cast.isEmpty()) item { Text(stringResource(R.string.wb_no_entries)) }
                            result.cast.forEachIndexed { index, person -> item("cast-$index") {
                                WorkbenchSectionCard {
                                    Text(person.name, style = MaterialTheme.typography.titleMedium)
                                    if (person.aliases.isNotBlank()) Text(stringResource(R.string.persona_aliases) + " · " + person.aliases)
                                    Text(person.about)
                                    Text(stringResource(R.string.wb_appearance) + " · " + person.looks)
                                    Text(stringResource(R.string.wb_outfit) + " · " + person.outfit)
                                    if (person.voice.isNotBlank()) Text(person.voice)
                                    if (person.pick.isNotBlank()) Text(person.pick)
                                }
                            } }
                        }
                        2 -> {
                            if (result.places.isEmpty() && result.cg == null) item { Text(stringResource(R.string.wb_no_entries)) }
                            result.places.forEachIndexed { index, place -> item("place-$index") {
                                WorkbenchSectionCard {
                                    Text(listOf(place.place, place.time).filter(String::isNotBlank).joinToString(" · "))
                                    PreviewSource(place.paragraphNo, paragraphs)
                                }
                            } }
                            result.cg?.let { cg -> item("cg") { WorkbenchSectionCard {
                                Text(stringResource(R.string.wb_chapter_cg)); Text(cg.description)
                                PreviewSource(cg.paragraphNo, paragraphs)
                            } } }
                        }
                        else -> {
                            item { Text(stringResource(R.string.wb_review_summary,
                                previous?.lines?.values?.sumOf { it.size } ?: 0, result.lines.values.sumOf { it.size },
                                previous?.places?.size ?: 0, result.places.size)) }
                            item { Text(stringResource(R.string.wb_flow_adoption_scope), style = MaterialTheme.typography.bodySmall) }
                            item { ChapterMarkChanges(previous, result) }
                            result.outfits.forEachIndexed { index, change -> item("outfit-$index") { WorkbenchSectionCard {
                                Text(change.name); Text(change.summary); Text(change.outfit)
                            } } }
                            item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                proposals.forEach { proposal ->
                    val person = proposal.existing
                    WorkbenchSectionCard {
                        Text(proposal.name, style = MaterialTheme.typography.titleSmall)
                        if (person == null) {
                            Text(stringResource(R.string.wb_new_character_will_add))
                            Text(proposal.description)
                            Text(proposal.appearance)
                        } else {
                            Text(stringResource(R.string.wb_old_value, person.description.ifBlank { "—" }))
                            Text(stringResource(R.string.wb_new_value, proposal.description.ifBlank { "—" }))
                            val flags = accepted[person.characterKey] ?: (false to false)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(flags.first, { accepted[person.characterKey] = it to flags.second }, enabled = !busy)
                                Text(stringResource(R.string.wb_accept_description))
                            }
                            Text(stringResource(R.string.wb_old_value, person.appearance.ifBlank { "—" }))
                            Text(stringResource(R.string.wb_new_value, proposal.appearance.ifBlank { "—" }))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(flags.second, { accepted[person.characterKey] = flags.first to it }, enabled = !busy && !person.appearanceLocked)
                                Text(stringResource(if (person.appearanceLocked) R.string.wb_appearance_locked_kept else R.string.wb_accept_appearance))
                            }
                            if (flags.second && !person.appearanceLocked &&
                                hasPortrait(person.characterKey)) {
                                Text(stringResource(R.string.wb_portrait_may_be_stale), color = MaterialTheme.colorScheme.tertiary)
                                TextButton(onClick = { onOpenLibrary(person.characterKey) }) { Text(stringResource(R.string.wb_open_library)) }
                            }
                        }
                    }
                }
                            } }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.wb_flow_later)) }
                TextButton(onClick = onEdit, enabled = !busy) { Text(stringResource(R.string.wb_edit_result)) }
                Button(onClick = { onConfirm(accepted.map { entry -> ChapterCharacterChange(entry.key, entry.value.first, entry.value.second,
                    proposals.firstOrNull { it.existing?.characterKey == entry.key }?.existing) }) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.wb_adopt))
                }
            }
        }
    }
}

@Composable
private fun PreviewSource(number: Int, paragraphs: List<NovelChapterParagraph>) {
    var expanded by rememberSaveable(number) { mutableStateOf(false) }
    val paragraph = paragraphs.firstOrNull { it.paragraphNo == number }
    Text(paragraph?.text.orEmpty().take(120).ifBlank { stringResource(R.string.wb_flow_source_missing) }, style = MaterialTheme.typography.bodyMedium)
    if (paragraph != null) {
        TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.wb_open_source)) }
        if (expanded) Text(paragraph.text)
    }
}

/** Show actual changed records rather than inventing a model summary. */
@Composable
private fun ChapterMarkChanges(previous: NovelMarkResult?, result: NovelMarkResult) {
    val before = remember(previous) { chapterPreviewRecords(previous) }
    val after = remember(result) { chapterPreviewRecords(result) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (before.keys + after.keys).filter { before[it] != after[it] }.forEach { key ->
            WorkbenchSectionCard {
                Text(stringResource(when { key.startsWith("line:") -> R.string.wb_flow_dialogues; key.startsWith("place:") -> R.string.wb_flow_scenes; else -> R.string.wb_chapter_cg }) + " · " + key.substringAfter(':'))
                Text(stringResource(R.string.wb_old_value, before[key] ?: "—"))
                Text(stringResource(R.string.wb_new_value, after[key] ?: "—"))
            }
        }
    }
}

internal fun chapterPreviewRecords(result: NovelMarkResult?): Map<String, String> = buildMap {
    result?.lines?.toSortedMap()?.forEach { (n, quotes) -> put("line:$n", quotes.joinToString(" · ") { it?.let { q -> "${q.who} / ${q.face}" } ?: "—" }) }
    result?.places?.forEach { put("place:${it.paragraphNo}", "${it.place} · ${it.time}") }
    result?.cg?.let { put("cg:${it.paragraphNo}", it.description) }
}
