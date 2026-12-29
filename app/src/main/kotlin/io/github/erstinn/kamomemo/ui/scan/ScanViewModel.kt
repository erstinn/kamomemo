package io.github.erstinn.kamomemo.ui.scan

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.erstinn.kamomemo.Services
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import io.github.erstinn.kamomemo.core.vocab.VocabFilter
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import io.github.erstinn.kamomemo.data.Scan
import io.github.erstinn.kamomemo.ocr.Pictures
import io.github.erstinn.kamomemo.pc.PcResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
    val mode: Mode = Mode.VOCAB,
    val sentences: List<String> = emptyList(),
    /** Null while the words are still being looked up. */
    val words: List<VocabWord>? = null,
    /** Words left out because they are known or too easy. */
    val hidden: Int = 0,
    val copiedKeys: Set<String> = emptySet(),
    val selection: Selection? = null,
    val reading: Boolean = false,
    val sending: Boolean = false,
) {
    val selectedWord: VocabWord? get() = (selection as? Selection.Word)?.let { chosen -> words?.find { it.key == chosen.key } }

    val selectedText: String?
        get() = when (val selection = selection) {
            is Selection.Word -> selectedWord?.form
            is Selection.Sentence -> sentences.getOrNull(selection.index)
            null -> null
        }
}

/** A short notice at the bottom of the screen. */
data class Message(val text: String, val kind: Kind = Kind.SUCCESS, val action: String? = null, val onAction: () -> Unit = {}) {
    enum class Kind { SUCCESS, ERROR }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModel(private val services: Services, private val saved: SavedStateHandle) : ViewModel() {
    private val scanId = saved.getStateFlow<Long?>(SCAN, null)
    private val mode = saved.getStateFlow(MODE, Mode.VOCAB)
    private val selection = MutableStateFlow<Selection?>(null)
    private val reading = MutableStateFlow(false)
    private val sending = MutableStateFlow(false)
    private val _image = MutableStateFlow<Bitmap?>(null)
    private val _confirm = MutableStateFlow<PcResult.ConfirmHostKey?>(null)
    private val _messages = Channel<Message>(Channel.BUFFERED)
    private var readingJob: Job? = null

    /** The picture of the open scan, for checking the text against. */
    val image: StateFlow<Bitmap?> = _image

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

    private val filter: Flow<VocabFilter> = combine(services.settings.settings, services.scans.knownWords) { settings, known ->
        VocabFilter(settings.level, settings.showUnlisted, known.mapTo(mutableSetOf()) { it.wordKey })
    }

    private val copied = scanId.flatMapLatest { id -> if (id == null) flowOf(emptySet()) else services.scans.copiedKeys(id) }

    private data class Interaction(val mode: Mode, val selection: Selection?, val reading: Boolean, val sending: Boolean)

    val state: StateFlow<ScanState> = combine(
        analysis,
        filter,
        copied,
        combine(mode, selection, reading, sending, ::Interaction),
    ) { analysis, filter, copied, interaction ->
        val words = analysis.words?.filter(filter::accepts)
        ScanState(
            scanId = analysis.scan?.id,
            text = analysis.scan?.text.orEmpty(),
            mode = interaction.mode,
            sentences = analysis.sentences,
            words = words,
            hidden = (analysis.words?.size ?: 0) - (words?.size ?: 0),
            copiedKeys = copied,
            selection = interaction.selection,
            reading = interaction.reading,
            sending = interaction.sending,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanState())

    init {
        viewModelScope.launch {
            try {
                services.vocabulary.warmUp()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Reported when the first scan needs it.
            }
        }
        scanId.value?.let(::loadImage)
    }

    fun read(resolver: ContentResolver, uri: Uri, onDone: () -> Unit = {}) {
        readingJob?.cancel()
        readingJob = viewModelScope.launch {
            reading.value = true
            try {
                val picture = withContext(Dispatchers.IO) { Pictures.load(resolver, uri) }
                val text = services.reader.read(picture)
                if (text.isBlank()) {
                    show("No Japanese text found. Try a closer or sharper picture.", Message.Kind.ERROR)
                } else {
                    val (thumbnail, display) = withContext(Dispatchers.Default) {
                        Pictures.thumbnail(picture) to Pictures.forDisplay(picture)
                    }
                    val id = services.scans.save(text, thumbnail)
                    open(id, display)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("This picture could not be read: ${e.message}", Message.Kind.ERROR)
            } finally {
                reading.value = false
                onDone()
            }
        }
    }

    fun openScan(id: Long) {
        if (id == scanId.value) return
        open(id, null)
        loadImage(id)
    }

    private fun open(id: Long, picture: Bitmap?) {
        selection.value = null
        _image.value = picture
        saved[SCAN] = id
    }

    private fun loadImage(id: Long) {
        viewModelScope.launch(Dispatchers.Default) {
            val picture = services.scans.image(id)?.let { Pictures.decode(it) }
            if (scanId.value == id) _image.value = picture
        }
    }

    /** Back: stops reading a picture, or else leaves the open scan. */
    fun back() {
        if (reading.value) readingJob?.cancel() else close()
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

    fun setText(text: String) {
        val id = scanId.value ?: return
        selection.value = null
        viewModelScope.launch { services.scans.setText(id, text.trim()) }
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

    fun copyToPc() {
        val current = state.value
        val text = current.selectedText ?: return
        send(text, current)
    }

    private fun send(text: String, from: ScanState?) {
        if (sending.value) return
        viewModelScope.launch {
            sending.value = true
            val result = try {
                services.pc.send(text)
            } finally {
                sending.value = false
            }
            when (result) {
                PcResult.Sent -> {
                    from?.let(::recordCopy)
                    show("Copied to your PC")
                }
                is PcResult.ConfirmHostKey -> {
                    pending = { send(text, from) }
                    _confirm.value = result
                }
                PcResult.NotSetUp -> show("Tell KamoMemo about your PC first", Message.Kind.ERROR, SETTINGS)
                is PcResult.Failed -> show(result.message, Message.Kind.ERROR, SETTINGS)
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
            services.pc.trust(question.target, question.hostKey)
            retry?.invoke()
        }
    }

    fun sendTestText() = send("KamoMemo こんにちは 🦆", null)

    private fun recordCopy(from: ScanState) {
        val id = from.scanId ?: return
        val word = from.selectedWord ?: return
        val sentence = from.sentences.getOrNull(word.sentenceIndex) ?: return
        viewModelScope.launch { services.scans.recordCopy(id, word, sentence) }
    }

    private fun show(text: String, kind: Message.Kind = Message.Kind.SUCCESS, action: String? = null, onAction: () -> Unit = {}) {
        _messages.trySend(Message(text, kind, action, onAction))
    }

    companion object {
        /** The action of a message that the screen answers by opening the settings. */
        const val SETTINGS = "Settings"
        private const val SCAN = "scan"
        private const val MODE = "mode"
    }
}
