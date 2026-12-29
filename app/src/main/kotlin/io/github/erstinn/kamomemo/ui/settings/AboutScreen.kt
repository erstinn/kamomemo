package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.BuildConfig
import io.github.erstinn.kamomemo.ui.DuckPond
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AboutScreen(dictionaryDate: String?, onBack: () -> Unit) {
    Scaffold(topBar = { PondTopBar("About", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DuckPond()
            Text("KamoMemo ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall)
            Panel {
                Heading("Dictionary")
                Credit(
                    "This app uses the JMdict/EDICT dictionary files. These files are the property of the Electronic Dictionary " +
                        "Research and Development Group, and are used in conformance with the Group's licence " +
                        "(Creative Commons Attribution-ShareAlike 4.0)." +
                        dictionaryDate?.let { " JMdict version of $it." }.orEmpty(),
                    "EDRDG" to "https://www.edrdg.org/",
                    "JMdict" to "https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project",
                    "Licence" to "https://www.edrdg.org/edrdg/licence.html",
                )
                Credit(
                    "Converted from the JSON files of jmdict-simplified by Dmitry Shpika (CC BY-SA 4.0).",
                    "jmdict-simplified" to "https://github.com/scriptin/jmdict-simplified",
                )
            }
            Panel {
                Heading("JLPT levels")
                Credit(
                    "From the word lists of Jonathan Waller's JLPT Resources (CC BY). There are no official lists, so the levels are estimates.",
                    "JLPT Resources" to "https://www.tanos.co.uk/jlpt/",
                    "CC BY 4.0" to "https://creativecommons.org/licenses/by/4.0/",
                )
                Credit(
                    "Matched to JMdict entries by Stephen Kraus in yomitan-jlpt-vocab (CC BY-SA 4.0).",
                    "yomitan-jlpt-vocab" to "https://github.com/stephenmk/yomitan-jlpt-vocab",
                )
                Credit(
                    "The dictionary database in this app combines JMdict with these levels, and is itself available under CC BY-SA 4.0.",
                    "CC BY-SA 4.0" to "https://creativecommons.org/licenses/by-sa/4.0/",
                )
            }
            Panel {
                Heading("Privacy")
                Text(
                    "Text recognition and the dictionary work offline. Scans, words and settings stay on this phone and are left out of " +
                        "backups. Text leaves the phone only when you tap “Copy to Arch”, and goes only to your PC.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Credit(
                    "Text recognition is by Google's ML Kit. Google states that ML Kit does not send your pictures or text to it, " +
                        "but may send usage and performance figures about itself.",
                    "ML Kit data disclosure" to "https://developers.google.com/ml-kit/android-data-disclosure",
                )
            }
            Panel {
                Heading("Software and font")
                Licence("Kuromoji and the IPADIC dictionary", "Atilika Inc. and NAIST", "kuromoji-notice.txt", "apache-2.0.txt")
                Licence("AndroidX, Jetpack Compose, Kotlin, Material icons", "Google and JetBrains, Apache License 2.0", "apache-2.0.txt")
                Licence("JSch", "JCraft and Matthias Wiedemann, BSD-style licence", "jsch.txt")
                Licence("Bouncy Castle", "The Legion of the Bouncy Castle", "bouncycastle.txt")
                Licence("Rounded M+ 1c", "The Rounded M+ Project Authors, SIL Open Font License", "mplus-rounded.txt")
            }
        }
    }
}

@Composable
private fun Credit(text: String, vararg links: Pair<String, String>) {
    val style = TextLinkStyles(SpanStyle(color = Pond.DeepTeal, textDecoration = TextDecoration.Underline))
    Text(
        buildAnnotatedString {
            append(text)
            append("\n")
            links.forEachIndexed { index, (label, url) ->
                if (index > 0) append("  ·  ")
                withLink(LinkAnnotation.Url(url, style)) { append(label) }
            }
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Licence(name: String, holder: String, vararg files: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    val assets = LocalContext.current.assets
    Column {
        Text(name, style = MaterialTheme.typography.titleSmall)
        Text(holder, style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal)
        TextButton({ open = !open }) {
            Text(if (open) "Hide licence" else "Read licence", color = Pond.DeepTeal, style = MaterialTheme.typography.labelMedium)
        }
        if (open) {
            val text by produceState("") {
                value = withContext(Dispatchers.IO) {
                    files.joinToString("\n\n") { file -> assets.open("licenses/$file").bufferedReader().use { it.readText() } }
                }
            }
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}
