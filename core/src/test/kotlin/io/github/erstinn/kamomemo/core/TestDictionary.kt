package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.zip.GZIPInputStream

/** The dictionary the app ships, opened with JDBC. */
object TestDictionary {
    val dictionary by lazy { Dictionary(JdbcDatabase(DriverManager.getConnection("jdbc:sqlite:${unpack().path}"))) }

    private fun unpack(): File {
        val file = File.createTempFile("jmdict", ".db").apply { deleteOnExit() }
        GZIPInputStream(File(System.getProperty("kamomemo.dictionary")).inputStream()).use { input ->
            file.outputStream().use(input::copyTo)
        }
        return file
    }

    private class JdbcDatabase(private val connection: Connection) : DictionaryDatabase {
        override fun <T> query(sql: String, args: List<String>, read: (DictionaryDatabase.Row) -> T): List<T> =
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { i, arg -> statement.setString(i + 1, arg) }
                val results = statement.executeQuery()
                buildList { while (results.next()) add(read(JdbcRow(results))) }
            }
    }

    private class JdbcRow(private val results: ResultSet) : DictionaryDatabase.Row {
        override fun string(column: Int): String = results.getString(column + 1)
        override fun intOrNull(column: Int): Int? = results.getInt(column + 1).takeUnless { results.wasNull() }
    }
}
