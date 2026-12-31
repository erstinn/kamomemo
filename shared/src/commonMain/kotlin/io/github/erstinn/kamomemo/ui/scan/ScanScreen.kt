package io.github.erstinn.kamomemo.ui.scan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.core.dict.DictEntry
import io.github.erstinn.kamomemo.core.dict.Sense
import io.github.erstinn.kamomemo.core.dict.TagLabels
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import io.github.erstinn.kamomemo.data.Computer
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.ic_camera
import io.github.erstinn.kamomemo.resources.ic_check
import io.github.erstinn.kamomemo.resources.ic_computer
import io.github.erstinn.kamomemo.resources.ic_copy
import io.github.erstinn.kamomemo.resources.ic_edit
import io.github.erstinn.kamomemo.resources.ic_expand
import io.github.erstinn.kamomemo.resources.ic_gallery
import io.github.erstinn.kamomemo.resources.ic_history
import io.github.erstinn.kamomemo.resources.ic_settings
import io.github.erstinn.kamomemo.ui.ButtonColor
import io.github.erstinn.kamomemo.ui.DuckPond
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondIconButton
import io.github.erstinn.kamomemo.ui.PondSnackbar
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.Tag
import io.github.erstinn.kamomemo.ui.theme.Pond
import org.jetbrains.compose.resources.painterResource

class ScanActions(
    val takePhoto: () -> Unit = {},
    val pickImage: () -> Unit = {},
    val stop: () -> Unit = {},
    val openHistory: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val close: () -> Unit = {},
    val edit: () -> Unit = {},
    val setMode: (Mode) -> Unit = {},
    val toggle: (Selection) -> Unit = {},
    val split: (VocabWord) -> Unit = {},
    val merge: (String) -> Unit = {},
    val markKnown: (VocabWord) -> Unit = {},
    val copy: (String) -> Unit = {},
    val copyTo: (Computer?) -> Unit = {},
)

@Composable
fun ScanScreen(state: ScanState, actions: ScanActions, snackbars: SnackbarHostState) {
    val open = state.scanId != null && !state.reading
    Scaffold(
        topBar = {
            PondTopBar("KamoMemo", onBack = if (open) actions.close else null) {
                if (open) {
                    PondIconButton(Res.drawable.ic_camera, "Take a photo", actions.takePhoto)
                    PondIconButton(Res.drawable.ic_gallery, "Choose a picture", actions.pickImage)
                }
                PondIconButton(Res.drawable.ic_history, "History", actions.openHistory)
                PondIconButton(Res.drawable.ic_settings, "Settings", actions.openSettings)
            }
        },
        bottomBar = { if (open) BottomArea(state, actions) },
        snackbarHost = { SnackbarHost(snackbars) { PondSnackbar(it) } },
    ) { padding ->
        when {
            state.progress != null -> Home(padding, "Reading…", "Paddling through your picture.", busy = true) {
                Progress(state.progress)
                Spacer(Modifier.height(20.dp))
                PondButton("Stop", actions.stop, Modifier.fillMaxWidth(), color = ButtonColor.PLAIN)
            }
            open -> Column(Modifier.padding(padding)) {
                ModeRow(state.mode, actions)
                if (state.corrections.isNotEmpty()) CorrectionRow(state, actions)
                when (state.mode) {
                    Mode.VOCAB -> Words(state, actions)
                    Mode.SENTENCE -> Sentences(state, actions)
                }
            }
            else -> Home(padding, "Hello, little duck!", "Which words shall we fish for today?", busy = false) {
                PondButton("Take a photo", actions.takePhoto, Modifier.fillMaxWidth(), Res.drawable.ic_camera, height = 64.dp)
                Spacer(Modifier.height(12.dp))
                PondButton("Choose a picture", actions.pickImage, Modifier.fillMaxWidth(), Res.drawable.ic_gallery, ButtonColor.BLUE, height = 64.dp)
                Spacer(Modifier.height(16.dp))
                Text(
                    "You can also share a picture to KamoMemo from another app.",
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Pond.SoftTeal,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Home(padding: PaddingValues, title: String, subtitle: String, busy: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(padding)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        DuckPond(busy = busy)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.displaySmall)
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Pond.SoftTeal)
        Spacer(Modifier.height(24.dp))
        content()
    }
}

@Composable
private fun Progress(done: Float) {
    val shown by animateFloatAsState(done, label = "progress")
    LinearProgressIndicator(
        { shown },
        Modifier.fillMaxWidth().height(10.dp),
        color = Pond.DucklingYellow,
        trackColor = Pond.PondBlue,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Composable
private fun ModeRow(mode: Mode, actions: ScanActions) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .background(Pond.PondBlue, RoundedCornerShape(18.dp))
                .padding(4.dp)
                .selectableGroup(),
        ) {
            ModeTab("Vocab", mode == Mode.VOCAB, Modifier.weight(1f)) { actions.setMode(Mode.VOCAB) }
            ModeTab("Sentence", mode == Mode.SENTENCE, Modifier.weight(1f)) { actions.setMode(Mode.SENTENCE) }
        }
        PondButton("Edit", actions.edit, icon = Res.drawable.ic_edit, color = ButtonColor.APRICOT, height = 52.dp)
    }
}

@Composable
private fun ModeTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Pond.DucklingYellow else Color.Transparent)
            .selectable(selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** Says that the text is not quite what was read, and leads to where one can look at that. */
@Composable
private fun CorrectionRow(state: ScanState, actions: ScanActions) {
    val made = state.corrections.count { it.isMadeIn(state.text) }
    val doubtful = state.corrections.size - made
    fun characters(count: Int) = if (count == 1) "1 character" else "$count characters"
    val text = when {
        doubtful == 0 -> characters(made) + " corrected"
        made == 0 -> characters(doubtful) + " may be wrong"
        else -> characters(made) + " corrected, $doubtful more may be wrong"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Review", role = Role.Button, onClick = actions.edit)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal)
        Text("Review", style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(state: ScanState, actions: ScanActions) {
    val words = state.words
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (words == null) {
            Note("Looking up words…")
            return@Column
        }
        if (words.isEmpty()) {
            Note(if (state.hidden > 0) "Every word here is one you know. Quack!" else "No words found in this text.")
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (word in words) {
                val selected = state.selectedWord?.key == word.key
                WordChip(word, selected, word.key in state.copiedKeys) { actions.toggle(Selection.Word(word.key)) }
            }
        }
        if (state.hidden > 0) Note("${state.hidden} hidden: already known or below your level")
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal)
}

@Composable
private fun WordChip(word: VocabWord, selected: Boolean, copied: Boolean, onClick: () -> Unit) {
    Tile(selected, onClick) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                // An empty line keeps kana words level with the others.
                Text(word.reading.orEmpty(), style = MaterialTheme.typography.labelSmall, color = Pond.SoftTeal)
                Text(word.form, style = MaterialTheme.typography.titleLarge)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                word.jlpt?.let { Tag("N$it", if (selected) Color.White else Pond.PondBlue) }
                if (copied) {
                    Icon(
                        painterResource(Res.drawable.ic_check),
                        "Copied before",
                        Modifier.size(18.dp).background(Pond.LilyMint, RoundedCornerShape(9.dp)).padding(2.dp),
                        tint = Pond.DeepTeal,
                    )
                }
            }
        }
    }
}

@Composable
private fun Sentences(state: ScanState, actions: ScanActions) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(state.sentences) { index, sentence ->
            val choice = Selection.Sentence(index)
            Tile(state.selection == choice, { actions.toggle(choice) }, Modifier.fillMaxWidth()) {
                Text(sentence, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Something to select: white with a faint outline, or yellow with a bold one like the duck. */
@Composable
internal fun Tile(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) Pond.DucklingYellow else Color.White,
        contentColor = Pond.DeepTeal,
        border = if (selected) BorderStroke(2.5.dp, Pond.DeepTeal) else BorderStroke(1.5.dp, Pond.VanillaShade),
        content = content,
    )
}

/** The meaning of the selected word, and below it the two buttons, which are never covered. */
@Composable
private fun BottomArea(state: ScanState, actions: ScanActions) {
    Column(Modifier.background(Pond.Vanilla)) {
        val word = state.selectedWord
        AnimatedVisibility(word != null, enter = expandVertically(), exit = shrinkVertically()) {
            if (word != null) MeaningPanel(word, actions)
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val text = state.selectedText
            PondButton(
                "Copy",
                { text?.let(actions.copy) },
                Modifier.weight(1f),
                Res.drawable.ic_copy,
                enabled = text != null,
                height = 68.dp,
            )
            val several = state.computers.size > 1
            SendButton(state, actions, Modifier.weight(if (several) 1.4f else 1f))
        }
    }
}

/** Sends to the computer used last. With several computers, a list of them opens beside it. */
@Composable
private fun SendButton(state: ScanState, actions: ScanActions, modifier: Modifier) {
    val enabled = state.selectedText != null && !state.sending
    val name = state.computer?.name ?: "computer"
    if (state.computers.size < 2) {
        PondButton(
            if (state.sending) "Sending…" else "Copy to $name",
            { actions.copyTo(state.computer) },
            modifier,
            Res.drawable.ic_computer,
            ButtonColor.BLUE,
            enabled = enabled,
            height = 68.dp,
        )
        return
    }
    var choosing by remember { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PondButton(
            if (state.sending) "Sending…" else name,
            { actions.copyTo(state.computer) },
            Modifier.weight(1f),
            Res.drawable.ic_computer,
            ButtonColor.BLUE,
            enabled = enabled,
            height = 68.dp,
            caption = "Copy to",
        )
        Box {
            PondButton(
                "",
                { choosing = true },
                Modifier.width(50.dp).semantics { contentDescription = "Copy to another computer" },
                Res.drawable.ic_expand,
                ButtonColor.BLUE,
                enabled = enabled,
                height = 68.dp,
            )
            DropdownMenu(choosing, { choosing = false }, containerColor = Color.White, shape = MaterialTheme.shapes.medium) {
                state.computers.forEach { computer ->
                    DropdownMenuItem(
                        text = { Text(computer.name, style = MaterialTheme.typography.titleMedium) },
                        onClick = {
                            choosing = false
                            actions.copyTo(computer)
                        },
                        modifier = Modifier.heightIn(min = 56.dp),
                        leadingIcon = {
                            val icon = if (computer.id == state.computer?.id) Res.drawable.ic_check else Res.drawable.ic_computer
                            Icon(painterResource(icon), null, tint = Pond.DeepTeal)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MeaningPanel(word: VocabWord, actions: ScanActions) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.large,
        color = Pond.PondBlue,
        contentColor = Pond.DeepTeal,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(word.form, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge)
                word.reading?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                word.jlpt?.let { Tag("N$it", Color.White) }
            }
            Column(
                Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (word.entries.isEmpty()) {
                    Text("Not in the dictionary. It may be a name.", style = MaterialTheme.typography.bodyMedium)
                }
                Senses(word.senses)
                for (entry in word.entries.drop(1)) OtherEntry(word, entry)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PondButton("I know this", { actions.markKnown(word) }, icon = Res.drawable.ic_check, color = ButtonColor.MINT, height = 46.dp)
                if (word.isCompound) {
                    PondButton("Split", { actions.split(word) }, color = ButtonColor.PLAIN, height = 46.dp)
                }
                word.splitFrom?.let { compound ->
                    PondButton("Merge $compound", { actions.merge(compound) }, color = ButtonColor.PLAIN, height = 46.dp)
                }
            }
        }
    }
}

/** Another word with the same spelling, in case the first guess was wrong. */
@Composable
private fun OtherEntry(word: VocabWord, entry: DictEntry) {
    val headword = entry.kana.first().text + entry.kanji.firstOrNull()?.let { "【${it.text}】" }.orEmpty()
    Text("or $headword", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall)
    Senses(entry.sensesFor(word.form, null))
}

@Composable
private fun Senses(senses: List<Sense>) {
    senses.forEachIndexed { index, sense ->
        val labels = TagLabels.partOfSpeech(sense)
        val repeated = index > 0 && labels == TagLabels.partOfSpeech(senses[index - 1])
        val text = buildAnnotatedString {
            if (senses.size > 1) append("${index + 1}. ")
            append(sense.glosses.joinToString("; "))
            val notes = (if (repeated) emptyList() else labels) + TagLabels.usage(sense)
            if (notes.isNotEmpty()) {
                withStyle(SpanStyle(color = Pond.SoftTeal, fontSize = MaterialTheme.typography.labelSmall.fontSize)) {
                    append("  " + notes.joinToString(", "))
                }
            }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
