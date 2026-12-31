package io.github.erstinn.kamomemo.core.dict

import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY

/** The dictionary as a file in the app, which iOS lets SQLite read in place. */
class FileDictionaryDatabase(path: String) : DictionaryDatabase {
    private val connection = BundledSQLiteDriver().open(path, SQLITE_OPEN_READONLY)

    override fun <T> query(sql: String, args: List<String>, read: (DictionaryDatabase.Row) -> T): List<T> {
        val statement = connection.prepare(sql)
        try {
            args.forEachIndexed { i, arg -> statement.bindText(i + 1, arg) }
            val row = StatementRow(statement)
            return buildList { while (statement.step()) add(read(row)) }
        } finally {
            statement.close()
        }
    }

    private class StatementRow(private val statement: SQLiteStatement) : DictionaryDatabase.Row {
        override fun string(column: Int): String = statement.getText(column)
        override fun intOrNull(column: Int): Int? = if (statement.isNull(column)) null else statement.getLong(column).toInt()
    }
}
