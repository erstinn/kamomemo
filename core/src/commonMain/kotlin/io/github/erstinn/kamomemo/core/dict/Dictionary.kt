package io.github.erstinn.kamomemo.core.dict

/** Read access to the database made by tools/build_dictionary.py. Not thread-safe. */
class Dictionary(private val database: DictionaryDatabase) {

    /** The entries used last, the most recent at the end. */
    private val cache = LinkedHashMap<String, List<DictEntry>>()

    /** All entries that can be written as [form], in JMdict order. */
    fun lookup(form: String): List<DictEntry> {
        val entries = cache.remove(form) ?: read(form)
        cache[form] = entries
        if (cache.size > 1000) cache.remove(cache.keys.first())
        return entries
    }

    private fun read(form: String): List<DictEntry> = database.query(LOOKUP, listOf(form)) { row ->
        DictEntry(
            id = checkNotNull(row.intOrNull(0)),
            jlpt = row.intOrNull(1),
            kanji = row.string(2).records().map(::writtenForm),
            kana = row.string(3).records().map(::writtenForm),
            senses = row.string(4).records().map(::sense),
        )
    }

    /** The day of the JMdict version the database was built from. */
    fun jmdictDate(): String =
        database.query("SELECT value FROM meta WHERE name = 'jmdict_date'", emptyList()) { it.string(0) }.single()

    private fun writtenForm(record: String): WrittenForm {
        val fields = record.split(FIELD)
        return WrittenForm(
            text = fields[0],
            common = 'c' in fields[1],
            searchOnly = 's' in fields[1],
            unusual = 'u' in fields[1],
            appliesTo = fields.getOrElse(2) { "" }.items(),
        )
    }

    private fun sense(record: String): Sense {
        val fields = record.split(FIELD).map { it.items() }
        return Sense(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], fields[6])
    }

    private fun String.records() = if (isEmpty()) emptyList() else split(RECORD)

    private fun String.items() = if (isEmpty()) emptyList() else split(ITEM)

    companion object {
        /** Must match SCHEMA_VERSION in tools/build_dictionary.py. */
        const val SCHEMA_VERSION = 1

        private const val RECORD = '\u001E'
        private const val FIELD = '\u001F'
        private const val ITEM = '\u001D'
        private const val LOOKUP =
            "SELECT e.id, e.jlpt, e.kanji, e.kana, e.senses FROM form f JOIN entry e ON e.id = f.entry_id " +
                "WHERE f.text = ? ORDER BY e.id"
    }
}
