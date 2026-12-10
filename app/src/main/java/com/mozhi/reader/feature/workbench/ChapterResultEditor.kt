package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.*

@Composable
internal fun ChapterResultEditor(original: NovelMarkResult, busy: Boolean, paragraphs: List<NovelChapterParagraph> = emptyList(), onDismiss: () -> Unit, onSave: (NovelMarkResult) -> Unit) {
    val lines = remember(original) { mutableStateListOf<NovelLineMark>().apply { original.lines.toSortedMap().forEach { (n, qs) -> add(NovelLineMark(n, qs)) } } }
    val places = remember(original) { mutableStateListOf<NovelPlaceMark>().apply { addAll(original.places) } }
    val cast = remember(original) { mutableStateListOf<NovelCastMark>().apply { addAll(original.cast) } }
    var cg by remember(original) { mutableStateOf(original.cg) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.94f), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.wb_edit_result), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.wb_result_edit_hint), style = MaterialTheme.typography.bodySmall)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.wb_chapter_dialogues), style = MaterialTheme.typography.titleMedium)
                    lines.forEachIndexed { lineIndex, line ->
                        WorkbenchSectionCard {
                            Text(stringResource(R.string.wb_paragraph, line.paragraphNo))
                            paragraphs.firstOrNull { it.paragraphNo == line.paragraphNo }?.let { Text(it.text, style = MaterialTheme.typography.bodyMedium) }
                            line.quotes.forEachIndexed { quoteIndex, quote ->
                                var speaker by remember(original, line.paragraphNo, quoteIndex) { mutableStateOf(quote?.who.orEmpty()) }
                                var face by remember(original, line.paragraphNo, quoteIndex) { mutableStateOf(quote?.face.orEmpty()) }
                                OutlinedTextField(speaker, { speaker = it.take(24); updateLine(lines, lineIndex, quoteIndex, speaker, face) },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wb_speaker)) })
                                OutlinedTextField(face, { face = it.take(4); updateLine(lines, lineIndex, quoteIndex, speaker, face) },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wb_expression)) })
                            }
                        }
                    }
                    Text(stringResource(R.string.wb_chapter_scenes), style = MaterialTheme.typography.titleMedium)
                    places.forEachIndexed { index, place ->
                        WorkbenchSectionCard {
                            Text(stringResource(R.string.wb_paragraph, place.paragraphNo))
                            var name by remember(original, place.paragraphNo) { mutableStateOf(place.place) }
                            var time by remember(original, place.paragraphNo) { mutableStateOf(place.time) }
                            OutlinedTextField(name, { name = it.take(30); places[index] = places[index].copy(place = name) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wb_scene_name)) })
                            OutlinedTextField(time, { time = it.take(20); places[index] = places[index].copy(time = time) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wb_scene_time)) })
                        }
                    }
                    Text(stringResource(R.string.wb_chapter_cast), style = MaterialTheme.typography.titleMedium)
                    cast.forEachIndexed { index, person ->
                        WorkbenchSectionCard {
                            Text(person.name)
                            var aliases by remember(original, person.name) { mutableStateOf(person.aliases) }
                            var looks by remember(original, person.name) { mutableStateOf(person.looks) }
                            var outfit by remember(original, person.name) { mutableStateOf(person.outfit) }
                            var about by remember(original, person.name) { mutableStateOf(person.about) }
                            OutlinedTextField(aliases, { aliases = it.take(120); cast[index] = cast[index].copy(aliases = aliases) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.persona_aliases)) })
                            OutlinedTextField(looks, { looks = it.take(600); cast[index] = cast[index].copy(looks = looks) }, Modifier.fillMaxWidth(), minLines = 2, label = { Text(stringResource(R.string.wb_appearance)) })
                            OutlinedTextField(outfit, { outfit = it.take(400); cast[index] = cast[index].copy(outfit = outfit) }, Modifier.fillMaxWidth(), minLines = 2, label = { Text(stringResource(R.string.wb_outfit)) })
                            OutlinedTextField(about, { about = it.take(120); cast[index] = cast[index].copy(about = about) }, Modifier.fillMaxWidth(), minLines = 2, label = { Text(stringResource(R.string.persona_description)) })
                        }
                    }
                    cg?.let { old ->
                        Text(stringResource(R.string.wb_chapter_cg), style = MaterialTheme.typography.titleMedium)
                        var description by remember(original, old.paragraphNo) { mutableStateOf(old.description) }
                        OutlinedTextField(description, { description = it.take(1000); cg = old.copy(description = description) }, Modifier.fillMaxWidth(), minLines = 3, label = { Text(stringResource(R.string.wb_scene_description)) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { onSave(NovelMarkResult(lines.associate { it.paragraphNo to it.quotes }, places.toList(), cast.toList(), cg, original.outfits)) }, enabled = !busy) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}

private fun updateLine(lines: MutableList<NovelLineMark>, lineIndex: Int, quoteIndex: Int, speaker: String, face: String) {
    val line = lines[lineIndex]
    val quotes = line.quotes.toMutableList()
    quotes[quoteIndex] = speaker.trim().takeIf(String::isNotEmpty)?.let { NovelQuoteMark(it, face.trim()) }
    lines[lineIndex] = line.copy(quotes = quotes)
}
