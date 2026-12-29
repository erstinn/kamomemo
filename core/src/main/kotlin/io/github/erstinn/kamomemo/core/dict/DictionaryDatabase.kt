package io.github.erstinn.kamomemo.core.dict

/**
 * The few things [Dictionary] needs from SQLite. The app implements this with Android's own
 * SQLite and the tests with JDBC, so both run the same queries on the same file.
 */
interface DictionaryDatabase {
    fun <T> query(sql: String, args: List<String>, read: (Row) -> T): List<T>

    interface Row {
        fun string(column: Int): String
        fun intOrNull(column: Int): Int?
    }
}
