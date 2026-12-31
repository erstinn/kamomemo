package io.github.erstinn.kamomemo.ui.history

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.data.CopiedWord
import io.github.erstinn.kamomemo.data.ScanWithWords
import io.github.erstinn.kamomemo.formatDate
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.ic_close
import io.github.erstinn.kamomemo.resources.ic_delete
import io.github.erstinn.kamomemo.resources.ic_search
import io.github.erstinn.kamomemo.ui.DuckPond
import io.github.erstinn.kamomemo.ui.PondDialog
import io.github.erstinn.kamomemo.ui.PondIconButton
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond
import org.jetbrains.compose.resources.painterResource

@Composable
fun HistoryScreen(
    query: String,
    /** Null while loading. */
    scans: List<ScanWithWords>?,
    onQuery: (String) -> Unit,
    onOpen: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onDeleteAll: () -> Unit,
    onBack: () -> Unit,
    thumbnail: suspend (Long) -> ImageBitmap?,
) {
    var deleting by remember { mutableStateOf<Long?>(null) }
    var deletingAll by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            PondTopBar("History", onBack) {
                if (!scans.isNullOrEmpty() && query.isBlank()) {
                    PondIconButton(Res.drawable.ic_delete, "Delete all scans", { deletingAll = true })
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding())) {
            OutlinedTextField(
                query,
                onQuery,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("Search words or text") },
                leadingIcon = { Icon(painterResource(Res.drawable.ic_search), null) },
                trailingIcon = { if (query.isNotEmpty()) PondIconButton(Res.drawable.ic_close, "Clear search", { onQuery("") }) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    focusedBorderColor = Pond.DeepTeal,
                    unfocusedBorderColor = Pond.VanillaShade,
                ),
            )
            when {
                scans == null -> Unit
                scans.isEmpty() -> Empty(searching = query.isNotBlank())
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp + padding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(scans, key = { it.scan.id }) { item ->
                        ScanCard(item, { onOpen(item.scan.id) }, { deleting = item.scan.id }, thumbnail)
                    }
                }
            }
        }
    }

    deleting?.let { id ->
        PondDialog("Delete this scan?", "Delete", { deleting = null; onDelete(id) }, { deleting = null }) {
            Text("Its text, picture and copied words are removed from this phone.", style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (deletingAll) {
        PondDialog("Delete every scan?", "Delete all", { deletingAll = false; onDeleteAll() }, { deletingAll = false }) {
            Text(
                "All texts, pictures and copied words are removed from this phone. Words you marked as known stay known.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Empty(searching: Boolean) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DuckPond()
        Text(if (searching) "Nothing found in this pond" else "Nothing here yet", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (searching) "Try the dictionary form or the reading." else "Every picture you scan is kept here, on this phone only.",
            style = MaterialTheme.typography.bodyLarge,
            color = Pond.SoftTeal,
        )
    }
}

@Composable
private fun ScanCard(item: ScanWithWords, onOpen: () -> Unit, onDelete: () -> Unit, thumbnail: suspend (Long) -> ImageBitmap?) {
    val picture by produceState<ImageBitmap?>(null, item.scan.id) { value = thumbnail(item.scan.id) }
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = Pond.PondBlue,
        contentColor = Pond.DeepTeal,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(16.dp)).background(Pond.PondShade)) {
                    picture?.let { Image(it, null, Modifier.matchParentSize().testTag("thumbnail"), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        formatDate(item.scan.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = Pond.SoftTeal,
                    )
                    Text(
                        item.scan.text.replace('\n', ' '),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PondIconButton(Res.drawable.ic_delete, "Delete this scan", onDelete)
            }
            if (item.copied.isNotEmpty()) CopiedWords(item.copied)
        }
    }
}

@Composable
private fun CopiedWords(words: List<CopiedWord>) {
    Column(
        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (word in words.sortedBy { it.copiedAt }) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(word.form, style = MaterialTheme.typography.titleMedium)
                    word.reading?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal) }
                }
                Text(highlighted(word), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The sentence with the word in bold, when it stands there in its dictionary form. */
private fun highlighted(word: CopiedWord) = buildAnnotatedString {
    val start = word.sentence.indexOf(word.form)
    if (start < 0) {
        append(word.sentence)
    } else {
        append(word.sentence.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(word.form) }
        append(word.sentence.substring(start + word.form.length))
    }
}
