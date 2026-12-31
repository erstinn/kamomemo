package io.github.erstinn.kamomemo.core.vocab

/** A word as it stands in the text, with what IPADIC says about it. "*" means that it says nothing. */
class Token internal constructor(val surface: String, private val feature: (Int) -> String) {
    val partOfSpeechLevel1 get() = feature(0)
    val partOfSpeechLevel2 get() = feature(1)
    val partOfSpeechLevel3 get() = feature(2)
    val conjugationType get() = feature(4)
    val baseForm get() = feature(6)
    val reading get() = feature(7)

    /** All nine columns, separated by commas. */
    internal val features get() = (0 until UnknownWords.FEATURES).joinToString(",", transform = feature)
}

/**
 * Splits Japanese text into words, the way Kuromoji does in its normal mode, with the IPADIC tables
 * from Kuromoji's own package. Kuromoji itself is a Java library and does not run on an iPhone.
 *
 * It tries every way to cut the text into known words and takes the cheapest: each word has a cost,
 * and so has each pair of neighbours.
 */
class Tokenizer(files: TokenizerFiles) {
    private val trie = WordTrie(files.read("doubleArrayTrie.bin"))
    private val words = KnownWords(files)
    private val characters = CharacterCategories(files.read("characterDefinitions.bin"))
    private val unknown = UnknownWords(files.read("unknownDictionary.bin"))
    private val connections = ConnectionCosts(files.read("connectionCosts.bin"))

    fun tokenize(text: String): List<Token> = stretches(text).flatMap { stretch ->
        val path = ArrayDeque<Node>()
        var node = cheapestPath(stretch).first
        while (node.table != null) {
            path.addFirst(node)
            node = checkNotNull(node.previous)
        }
        path.map { found ->
            val table = checkNotNull(found.table)
            Token(stretch.substring(found.start, found.end)) { table.feature(found.wordId, it) }
        }
    }

    /**
     * How unusual a text is. When one of two texts costs 700 less than the other, it is roughly
     * two or three times as likely that somebody wrote it.
     */
    fun cost(text: String): Int = stretches(text).sumOf { cheapestPath(it).second }

    /** Whether [text] is a word in its list, in this very form. */
    fun isWord(text: String): Boolean {
        trie.forEachWord(text, 0) { end, _ -> if (end == text.length) return true }
        return false
    }

    /** Each stretch up to a 。 or 、 is worked out by itself. */
    private fun stretches(text: String): List<String> = buildList {
        var start = 0
        while (start < text.length) {
            val stop = text.indexOfAny(charArrayOf('。', '、'), start)
            val end = if (stop < 0) text.length else stop + 1
            add(text.substring(start, end))
            start = end
        }
    }

    /** A candidate word. [cost] is that of the cheapest way to get to its end. */
    private class Node(val start: Int, val end: Int, val table: WordTable?, val wordId: Int, val rightId: Int, val cost: Int, val previous: Node?)

    /** The last word of the cheapest path, and what all of it costs. */
    private fun cheapestPath(text: String): Pair<Node, Int> {
        val endingAt = arrayOfNulls<MutableList<Node>>(text.length + 1)
        endingAt[0] = mutableListOf(Node(0, 0, null, 0, rightId = 0, cost = 0, previous = null))

        fun previousOf(start: Int, leftId: Int): Pair<Node, Int> {
            val candidates = checkNotNull(endingAt[start])
            var best = candidates[0]
            var bestCost = best.cost + connections.cost(best.rightId, leftId)
            for (i in 1 until candidates.size) {
                val cost = candidates[i].cost + connections.cost(candidates[i].rightId, leftId)
                if (cost < bestCost) {
                    best = candidates[i]
                    bestCost = cost
                }
            }
            return best to bestCost
        }

        fun add(start: Int, end: Int, table: WordTable, wordId: Int) {
            val (previous, cost) = previousOf(start, table.leftId(wordId))
            val node = Node(start, end, table, wordId, table.rightId(wordId), cost + table.cost(wordId), previous)
            val nodes = endingAt[end] ?: mutableListOf<Node>().also { endingAt[end] = it }
            nodes += node
        }

        var unknownEnd = -1
        for (start in text.indices) {
            if (endingAt[start] == null) continue
            var found = false
            trie.forEachWord(text, start) { end, group ->
                found = true
                words.forEachId(group) { add(start, end, words, it) }
            }
            if (unknownEnd > start) continue
            characters.of(text[start]).forEachIndexed { position, category ->
                if (found && !characters.alwaysTried(category)) return@forEachIndexed
                var end = start + 1
                if (characters.grouped(category)) {
                    while (end < text.length && characters.of(text[end]).getOrNull(position) == category) end++
                }
                for (wordId in unknown.ids(category)) add(start, end, unknown, wordId)
                unknownEnd = end
            }
        }

        return previousOf(text.length, leftId = 0)
    }
}
