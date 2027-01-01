package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.platformLibraries
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.ui.DuckPond
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond

@Composable
fun AboutScreen(version: String, dictionaryDate: String?, onBack: () -> Unit) {
    Scaffold(topBar = { PondTopBar("About", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DuckPond()
            Text("KamoMemo $version", style = MaterialTheme.typography.headlineSmall)
            Panel {
                Heading("Text recognition")
                Credit(
                    "Text is read by a neural network from NDLOCR-Lite by the National Diet Library of Japan (CC BY 4.0). " +
                        "It was changed for this app, to be smaller and faster.",
                    "NDLOCR-Lite" to "https://github.com/ndl-lab/ndlocr-lite",
                    "CC BY 4.0" to "https://creativecommons.org/licenses/by/4.0/",
                )
                Credit(
                    "Two others, from PP-OCRv6 by the PaddlePaddle authors (Apache License 2.0), find the lines and help with " +
                        "what is hard to read. They were converted by OnnxOCR, and the second was made smaller for this app.",
                    "PaddleOCR" to "https://github.com/PaddlePaddle/PaddleOCR",
                    "OnnxOCR" to "https://github.com/jingsongliujing/OnnxOCR",
                )
            }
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
                        "backups. Text leaves the phone only when you tap “Copy to” one of your computers, and goes only there.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Panel {
                Heading("Software and font")
                Licence("Kuromoji and the IPADIC dictionary", "Atilika Inc. and NAIST", "kuromoji-notice.txt", "apache-2.0.txt")
                Licence("AndroidX, Jetpack Compose, Kotlin, Material icons", "Google and JetBrains, Apache License 2.0", "apache-2.0.txt")
                Licence("ONNX Runtime", "Microsoft Corporation, MIT licence, with software of others", "onnxruntime.txt", "onnxruntime-notices.txt")
                Licence("PP-OCRv6", "The PaddlePaddle authors, Apache License 2.0", "apache-2.0.txt")
                platformLibraries.forEach { Licence(it.name, it.holder, *it.files) }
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
    Column {
        Text(name, style = MaterialTheme.typography.titleSmall)
        Text(holder, style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal)
        // What is in the public domain has no licence.
        if (files.isNotEmpty()) TextButton({ open = !open }) {
            Text(if (open) "Hide licence" else "Read licence", color = Pond.DeepTeal, style = MaterialTheme.typography.labelMedium)
        }
        if (open) {
            val paragraphs by produceState(emptyList<String>()) {
                value = files.flatMap { Res.readBytes("files/licenses/$it").decodeToString().split(Regex("\n{2,}")) }
            }
            // Some have thousands of lines. Only those that one can see are laid out.
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(paragraphs) { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
