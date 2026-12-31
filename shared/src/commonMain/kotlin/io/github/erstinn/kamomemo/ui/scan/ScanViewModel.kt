package io.github.erstinn.kamomemo.ui.scan

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.erstinn.kamomemo.Services
import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.correction.Corrector
import io.github.erstinn.kamomemo.core.correction.movedWith
import io.github.erstinn.kamomemo.core.ocr.Page
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import io.github.erstinn.kamomemo.core.vocab.VocabFilter
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import io.github.erstinn.kamomemo.data.Computer
import io.github.erstinn.kamomemo.data.Scan
import io.github.erstinn.kamomemo.data.Settings
import io.github.erstinn.kamomemo.ocr.PictureSource
import io.github.erstinn.kamomemo.ocr.decodeThumbnail
import io.github.erstinn.kamomemo.pc.PcResult
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { VOCAB, SENTENCE }

sealed interface Selection {
    data class Word(val key: String) : Selection
    data class Sentence(val index: Int) : Selection
}

data class ScanState(
    val scanId: Long? = null,
    val text: String = "",
    /** The characters that were probably misread. Most have been changed in [text] already. */
    val corrections: List<Correction> = emptyList(),
    val mode: Mode = Mode.VOCAB,
    val sentences: List<String> = emptyList(),
    /** Null while the words are still being looked up. */
    val words: List<VocabWord>? = null,
    /** Words left out because they are known or too easy. */
    val hidden: Int = 0,
    val copiedKeys: Set<String> = emptySet(),
    val selection: Selection? = null,
    /** How much of a picture has been read, from 0 to 1. Null when there is none to read. */
    val progress: Float? = null,
    val sending: Boolean = false,
    val computers: List<Computer> = emptyList(),
    /** Where text goes unless the user picks another one. */
    val computer: Computer? = null,
) {
    val reading: Boolean get() = progress != null

    val selectedWord: VocabWord? get() = (selection as? Selection.Word)?.let { chosen -> words?.find { it.key == chosen.key } }

    val selectedText: String?
        get() = when (val selection = selection) {
            is Selection.Word -> selectedWord?.form
            is Selection.Sentence -> sentences.getOrNull(selection.index)
            null -> null
        }
}

/** A short notice at the bottom of the screen. */
data class Message(
    val text: String,
    val kind: Kind = Kind.SUCCESS,
    val action: String? = null,
    /** The action leads to the settings of a computer. */
    val opens: Opens? = null,
    val onAction: () -> Unit = {},
) {
    enum class Kind { SUCCESS, ERROR }

    /** [computer] is null when there is none yet. */
    data class Opens(val computer: Int?)
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModel(private val services: Services, private val saved: SavedStateHandle) : ViewModel() {
    private val scanId = saved.getStateFlow<Long?>(SCAN, null)
    private val mode = saved.getStateFlow(MODE, Mode.VOCAB)
    private val selection = MutableStateFlow<Selection?>(null)
    private val progress = MutableStateFlow<Float?>(null)
    private val sending = MutableStateFlow(false)
    private val _image = MutableStateFlow<ImageBitmap?>(null)
    private val _confirm = MutableStateFlow<PcResult.ConfirmHostKey?>(null)
    private val _messages = Channel<Message>(Channel.BUFFERED)
    private var readingJob: Job? = null

    /** The picture of the open scan, for checking the text against. */
    val image: StateFlow<ImageBitmap?> = _image

    /** Set while the user has to compare the PC's fingerprint. */
    val confirm: StateFlow<PcResult.ConfirmHostKey?> = _confirm
    val messages: Flow<Message> = _messages.receiveAsFlow()

    private class Analysis(val scan: Scan?, val sentences: List<String> = emptyList(), val words: List<VocabWord>? = null)

    private val analysis: Flow<Analysis> = scanId
        .flatMapLatest { id -> if (id == null) flowOf(null) else services.scans.observe(id) }
        .distinctUntilChanged()
        .transformLatest { scan ->
            if (scan == null) {
                emit(Analysis(null))
                return@transformLatest
            }
            val sentences = SentenceSplitter.split(scan.text)
            // Sentences are ready at once; the first look into the dictionary can take a moment.
            emit(Analysis(scan, sentences))
            val words = try {
                services.vocabulary.analyze(sentences, scan.splitSet)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("The dictionary could not be opened: ${e.message}", Message.Kind.ERROR)
                emptyList()
            }
            emit(Analysis(scan, sentences, words))
            services.scans.indexWords(scan.id, words)
        }

    private val settings: Flow<Pair<Settings, VocabFilter>> =
        combine(services.settings.settings, services.scans.knownWords) { settings, known ->
            settings to VocabFilter(settings.level, settings.showUnlisted, known.mapTo(mutableSetOf()) { it.wordKey })
        }

    private val copied = scanId.flatMapLatest { id -> if (id == null) flowOf(emptySet()) else services.scans.copiedKeys(id) }

    private data class Interaction(val mode: Mode, val selection: Selection?, val progress: Float?, val sending: Boolean)

    val state: StateFlow<ScanState> = combine(
        analysis,
        settings,
        copied,
        combine(mode, selection, progress, sending, ::Interaction),
    ) { analysis, (settings, filter), copied, interaction ->
        val words = analysis.words?.filter(filter::accepts)
        ScanState(
            scanId = analysis.scan?.id,
            text = analysis.scan?.text.orEmpty(),
            corrections = analysis.scan?.correctionList.orEmpty(),
            mode = interaction.mode,
            sentences = analysis.sentences,
            words = words,
            hidden = (analysis.words?.size ?: 0) - (words?.size ?: 0),
            copiedKeys = copied,
            selection = interaction.selection,
            progress = interaction.progress,
            sending = interaction.sending,
            computers = settings.computers,
            computer = settings.computer,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanState())

    private val readerWarmUp: Job

    init {
        warmUp { services.vocabulary.warmUp() }
        readerWarmUp = warmUp { services.reader.warmUp() }
        scanId.value?.let(::loadImage)
    }

    private fun warmUp(part: suspend () -> Unit) = viewModelScope.launch {
        try {
            part()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Reported when the first scan needs it.
        }
    }

    fun read(source: PictureSource) {
        readerWarmUp.cancel()
        val previous = readingJob
        readingJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            progress.value = 0f
            try {
                val picture = withContext(Dispatchers.IO) { source.load() }
                val orientation = services.settings.settings.first().orientation
                val page = services.reader.read(picture, orientation, ::advance)
                if (page.text.isBlank()) {
                    show("No Japanese text found. Try a closer or sharper picture.", Message.Kind.ERROR)
                } else {
                    val (thumbnail, display) = withContext(Dispatchers.Default) {
                        picture.thumbnail() to picture.forDisplay()
                    }
                    val corrected = corrected(page)
                    val id = services.scans.save(corrected.text, thumbnail, corrected.corrections)
                    open(id, display)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("This picture could not be read: ${e.message}", Message.Kind.ERROR)
            } finally {
                progress.value = null
                source.discard()
            }
        }
    }

    private suspend fun corrected(page: Page): Corrector.Result = try {
        services.vocabulary.correct(page)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Without a dictionary the text stays as it was read. Looking up the words will say what is wrong.
        Corrector.Result(page.text, emptyList())
    }

    /** Several lines are read at once, so the news of them can come out of order. */
    private fun advance(done: Float) = progress.update { before -> before?.let { max(it, done) } }

    fun openScan(id: Long) {
        if (id == scanId.value) return
        open(id, null)
        loadImage(id)
    }

    private fun open(id: Long, picture: ImageBitmap?) {
        selection.value = null
        _image.value = picture
        saved[SCAN] = id
    }

    private fun loadImage(id: Long) {
        viewModelScope.launch(Dispatchers.Default) {
            val picture = services.scans.image(id)?.let { decodeThumbnail(it) }
            if (scanId.value == id) _image.value = picture
        }
    }

    /** Back: stops reading a picture, or else leaves the open scan. */
    fun back() {
        if (progress.value == null) return close()
        readingJob?.cancel()
        progress.value = null
    }

    fun close() {
        selection.value = null
        _image.value = null
        saved[SCAN] = null
    }

    fun setMode(mode: Mode) {
        selection.value = null
        saved[MODE] = mode
    }

    /** Selects, or clears the selection when it was selected already. */
    fun toggle(chosen: Selection) {
        selection.value = if (selection.value == chosen) null else chosen
    }

    /** Whoever has edited the text has seen the [corrections], so only those made are still of interest. */
    fun setText(text: String, corrections: List<Correction>) {
        val id = scanId.value ?: return
        selection.value = null
        val begun = text.trimStart()
        val moved = corrections.filter { it.isMadeIn(text) }.movedWith(text, begun).movedWith(begun, begun.trimEnd())
        viewModelScope.launch { services.scans.setText(id, begun.trimEnd(), moved) }
    }

    fun split(word: VocabWord) = changeSplits { it + word.form }

    fun merge(compound: String) = changeSplits { it - compound }

    private fun changeSplits(change: (Set<String>) -> Set<String>) {
        val id = scanId.value ?: return
        selection.value = null
        viewModelScope.launch {
            val scan = services.scans.observe(id).first() ?: return@launch
            services.scans.setSplits(id, change(scan.splitSet))
        }
    }

    fun markKnown(word: VocabWord) {
        selection.value = null
        viewModelScope.launch {
            services.scans.markKnown(word)
            show("${word.form} is hidden from now on", action = "Undo") {
                viewModelScope.launch { services.scans.forgetKnown(word.key) }
            }
        }
    }

    /** Call after the text went to the phone's clipboard. */
    fun copied() {
        recordCopy(state.value)
        show("Copied")
    }

    /** Sends the selection to [computer], which stays the first choice from then on. */
    fun copyTo(computer: Computer?) {
        val current = state.value
        val text = current.selectedText ?: return
        if (computer != null && computer.id != current.computer?.id) {
            viewModelScope.launch { services.settings.chooseComputer(computer.id) }
        }
        send(text, computer?.id, current)
    }

    private fun send(text: String, id: Int?, from: ScanState?) {
        if (sending.value) return
        viewModelScope.launch {
            sending.value = true
            val result = try {
                services.pc.send(text, id)
            } finally {
                sending.value = false
            }
            when (result) {
                is PcResult.Sent -> {
                    from?.let(::recordCopy)
                    show("Copied to ${result.computer.name}")
                }
                is PcResult.ConfirmHostKey -> {
                    pending = { send(text, id, from) }
                    _confirm.value = result
                }
                is PcResult.NotSetUp ->
                    show("Tell KamoMemo about ${result.computer?.name ?: "a computer"} first", result.computer)
                is PcResult.Failed -> show(result.message, result.computer)
            }
        }
    }

    private var pending: (() -> Unit)? = null

    fun answerConfirmation(trusted: Boolean) {
        val question = _confirm.value ?: return
        val retry = pending
        _confirm.value = null
        pending = null
        if (!trusted) {
            show("Nothing was sent", Message.Kind.ERROR)
            return
        }
        viewModelScope.launch {
            services.pc.trust(question.computer, question.hostKey)
            retry?.invoke()
        }
    }

    fun sendTestText(id: Int) = send("KamoMemo こんにちは 🦆", id, null)

    private fun recordCopy(from: ScanState) {
        val id = from.scanId ?: return
        val word = from.selectedWord ?: return
        val sentence = from.sentences.getOrNull(word.sentenceIndex) ?: return
        viewModelScope.launch { services.scans.recordCopy(id, word, sentence) }
    }

    /** Here rather than in the screen, which is gone by the time this is done. */
    fun removeComputer(id: Int) {
        viewModelScope.launch { services.settings.removeComputer(id) }
    }

    /** Something is wrong with [computer], or there is none. */
    private fun show(text: String, computer: Computer?) {
        _messages.trySend(Message(text, Message.Kind.ERROR, "Settings", opens = Message.Opens(computer?.id)))
    }

    private fun show(text: String, kind: Message.Kind = Message.Kind.SUCCESS, action: String? = null, onAction: () -> Unit = {}) {
        _messages.trySend(Message(text, kind, action, onAction = onAction))
    }

    companion object {
        private const val SCAN = "scan"
        private const val MODE = "mode"
    }
}
