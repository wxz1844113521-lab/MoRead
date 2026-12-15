package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File

@Composable
internal fun IllustrationCenterGallerySection(center: IllustrationCenterState) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    var detail by remember { mutableStateOf<IllustrationEntity?>(null) }
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.iv2_center_gallery_title), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        if (center.gallery.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.iv2_center_gallery_empty), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()) {
                items(center.gallery, key = { it.id }) { item ->
                    GalleryCard(item) { detail = item }
                }
            }
        }
    }
    detail?.let { item -> GalleryDetailDialog(item) { detail = null } }
}

@Composable
private fun GalleryCard(item: IllustrationEntity, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(0.75f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                val file = File(item.imagePath)
                if (file.isFile) {
                    AsyncImage(model = file, contentDescription = item.prompt, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.chapterIndex?.let { stringResource(R.string.iv2_center_gallery_meta, it + 1, "") }
                    ?: stringResource(R.string.iv2_center_no_book),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(item.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun GalleryDetailDialog(item: IllustrationEntity, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(item.displayName.ifBlank { stringResource(R.string.iv2_center_gallery_title) }) },
        text = {
            Column(Modifier.height(460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val file = File(item.imagePath)
                if (file.isFile) {
                    AsyncImage(model = file, contentDescription = item.prompt, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(12.dp)))
                }
                Text(stringResource(R.string.iv2_center_gallery_prompt), style = MaterialTheme.typography.titleSmall)
                Text(item.prompt, style = MaterialTheme.typography.bodySmall)
                if (item.sourceText.isNotBlank()) {
                    Text(stringResource(R.string.iv2_center_gallery_source), style = MaterialTheme.typography.titleSmall)
                    Text(item.sourceText, style = MaterialTheme.typography.bodySmall, maxLines = 6,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.iv2_center_close)) } })
}
