package io.github.erstinn.kamomemo

import io.github.erstinn.kamomemo.data.ScanRepository
import io.github.erstinn.kamomemo.data.SettingsStore
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.TextReader
import io.github.erstinn.kamomemo.pc.PcClipboard

/** Everything the screens need. Each phone puts in its own parts, and the tests theirs. */
class Services(
    val scans: ScanRepository,
    val settings: SettingsStore,
    val vocabulary: Vocabulary,
    val reader: TextReader,
    val pc: PcClipboard,
    val version: String,
)
