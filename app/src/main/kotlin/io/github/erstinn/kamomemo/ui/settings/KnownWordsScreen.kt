package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.data.KnownWord
import io.github.erstinn.kamomemo.ui.ButtonColor
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond

@Composable
fun KnownWordsScreen(words: List<KnownWord>, onShowAgain: (KnownWord) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { PondTopBar("Words I know", onBack) }) { padding ->
        if (words.isEmpty()) {
            Text(
                "Select a word and tap “I know this” to hide it from every scan. You can bring it back here.",
                Modifier.padding(padding).padding(20.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = Pond.SoftTeal,
            )
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(words, key = { it.wordKey }) { word ->
                Surface(shape = MaterialTheme.shapes.medium, color = Color.White, contentColor = Pond.DeepTeal) {
                    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(word.form, style = MaterialTheme.typography.titleMedium)
                            word.reading?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal) }
                        }
                        PondButton("Show again", { onShowAgain(word) }, color = ButtonColor.BLUE, height = 48.dp)
                    }
                }
            }
        }
    }
}
