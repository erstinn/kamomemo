package io.github.erstinn.kamomemo.core.vocab

/** Gives the contents of one of the .bin files in kuromoji-ipadic. */
fun interface TokenizerFiles {
    fun read(name: String): ByteArray
}

/** A file as Java writes it: numbers with the highest byte first. */
internal class Table(val bytes: ByteArray, private val offset: Int = 0) {
    fun byte(at: Int): Int = bytes[offset + at].toInt() and 0xFF

    fun short(at: Int): Int = (bytes[offset + at].toInt() shl 8) or byte(at + 1)

    fun char(at: Int): Int = short(at) and 0xFFFF

    fun int(at: Int): Int = (char(at) shl 16) or char(at + 2)

    /** A length in two bytes, and then as many bytes of UTF-8. */
    fun string(at: Int): String = bytes.decodeToString(offset + at + 2, offset + at + 2 + char(at))
}

/** Reads a [Table] from front to back. */
internal class TableReader(bytes: ByteArray) {
    private val table = Table(bytes)
    private var position = 0

    fun int(): Int = table.int(position).also { position += 4 }

    fun ints() = IntArray(int()) { int() }

    fun string(): String = table.string(position).also { position += 2 + table.char(position) }

    /** Rows with their number in front, ended by a negative one. */
    fun sparseRows(): Array<IntArray?> {
        val rows = arrayOfNulls<IntArray>(int())
        while (true) {
            val row = int()
            if (row < 0) return rows
            rows[row] = ints()
        }
    }
}

/** All spellings in the dictionary, as a double-array trie. */
internal class WordTrie(bytes: ByteArray) {
    private val compact = bytes[0].toInt() != 0
    private val size = Table(bytes, 1).int(0)
    private val base = Table(bytes, HEADER)
    private val check = Table(bytes, HEADER + size * 4)
    private val tail = Table(bytes, HEADER + size * 8)
    private val tailSize = Table(bytes, 1).int(4)

    /** Calls [onWord] for each word that begins at [start], shortest first, with its end and the group of entries it stands for. */
    inline fun forEachWord(text: String, start: Int, onWord: (end: Int, group: Int) -> Unit) {
        var node = 0
        var next = 1
        var i = start
        while (i < text.length) {
            val parent = node
            node = (if (compact) next else node + next) + text[i].code
            i++
            if (node !in 0 until size) return
            next = base.int(node * 4)
            if (next == 0 || check.int(node * 4) != parent) return
            if (next >= TAIL) {
                // Only one word is left, and the rest of it is spelled out.
                var rest = next - TAIL
                while (rest < tailSize) {
                    val char = tail.char(rest * 2)
                    if (char == END) onWord(i, node)
                    if (char == END || i == text.length || text[i].code != char) return
                    i++
                    rest++
                }
                return
            }
            val end = (if (compact) next else node + next) + END
            if (end in 0 until size && check.int(end * 4) == node) onWord(i, node)
        }
    }

    companion object {
        const val HEADER = 9
        const val TAIL = 100_000_000
        const val END = 1
    }
}

/** What the search needs to know about a word, and what IPADIC says about it. */
internal interface WordTable {
    fun leftId(wordId: Int): Int
    fun rightId(wordId: Int): Int
    fun cost(wordId: Int): Int
    fun feature(wordId: Int, column: Int): String
}

internal class KnownWords(files: TokenizerFiles) : WordTable {
    // These three start with their own length.
    private val entries = Table(files.read("tokenInfoDictionary.bin"), 4)
    private val partsOfSpeech = Table(files.read("tokenInfoPartOfSpeechMap.bin"), 4)
    private val texts = Table(files.read("tokenInfoFeaturesMap.bin"), 4)
    private val groups = Table(files.read("tokenInfoTargetMap.bin"))
    private val ids = 4 + groups.int(0) * 4 + 4

    private val numbers = entries.int(8)
    private val shortColumns = entries.int(12)
    private val entrySize = numbers * 2 + shortColumns + entries.int(16) * 4

    private fun entry(wordId: Int) = 20 + wordId * entrySize

    inline fun forEachId(group: Int, action: (Int) -> Unit) {
        val start = groups.int(4 + group * 4)
        if (start < 0) return
        for (i in 1..groups.int(ids + start * 4)) action(groups.int(ids + (start + i) * 4))
    }

    override fun leftId(wordId: Int) = entries.short(entry(wordId))
    override fun rightId(wordId: Int) = entries.short(entry(wordId) + 2)
    override fun cost(wordId: Int) = entries.short(entry(wordId) + 4)

    override fun feature(wordId: Int, column: Int): String {
        val columns = entry(wordId) + numbers * 2
        return if (column < shortColumns) partsOfSpeech.value(entries.byte(columns + column))
        else texts.value(entries.int(columns + shortColumns + (column - shortColumns) * 4))
    }

    private fun Table.value(number: Int) = string(int(4 + number * 4))
}

/** The kinds of characters, which decide how a word that is not in the dictionary is cut. */
internal class CharacterCategories(bytes: ByteArray) {
    private val definitions: Array<IntArray?>
    private val categories: Array<IntArray?>
    private val default: IntArray

    init {
        val reader = TableReader(bytes)
        definitions = reader.sparseRows()
        categories = reader.sparseRows()
        val names = List(reader.int()) { reader.string() }
        default = intArrayOf(names.indexOf("DEFAULT"))
    }

    fun of(char: Char): IntArray = categories[char.code] ?: default

    /** Whether to consider an unknown word even where the dictionary has one. */
    fun alwaysTried(category: Int) = checkNotNull(definitions[category])[0] == 1

    /** Whether characters of this kind that stand together make one word. */
    fun grouped(category: Int) = checkNotNull(definitions[category])[1] != 0
}

/** One set of entries for each kind of character. */
internal class UnknownWords(bytes: ByteArray) : WordTable {
    private val costs: List<IntArray>
    private val ids: List<IntArray>
    private val features: List<List<String>>

    init {
        val reader = TableReader(bytes)
        costs = List(reader.int()) { reader.ints() }
        ids = List(reader.int()) { reader.ints() }
        features = List(reader.int()) { List(reader.int()) { reader.string() } }
    }

    fun ids(category: Int) = ids[category]

    override fun leftId(wordId: Int) = costs[wordId][0]
    override fun rightId(wordId: Int) = costs[wordId][1]
    override fun cost(wordId: Int) = costs[wordId][2]
    override fun feature(wordId: Int, column: Int) = features[wordId].getOrElse(column) { "*" }

    companion object {
        const val FEATURES = 9
    }
}

/** How well two words go together: the right side of the first with the left side of the second. */
internal class ConnectionCosts(bytes: ByteArray) {
    private val size = Table(bytes).int(0)
    private val costs = Table(bytes, 8)

    fun cost(rightId: Int, leftId: Int) = costs.short((leftId + rightId * size) * 2)
}
