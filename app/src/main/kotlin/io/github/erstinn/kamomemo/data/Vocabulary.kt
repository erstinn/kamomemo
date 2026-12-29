package io.github.erstinn.kamomemo.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import io.github.erstinn.kamomemo.core.vocab.VocabAnalyzer
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The dictionary and the tokenizer. Both are slow to open and not thread-safe, so they share one thread. */
class Vocabulary(context: Context) {
    private val thread = Dispatchers.Default.limitedParallelism(1)
    private val dictionary by lazy { Dictionary(AndroidDictionaryDatabase.open(context)) }
    private val analyzer by lazy { VocabAnalyzer(dictionary) }

    /** Opens everything ahead of the first scan. */
    suspend fun warmUp() {
        withContext(thread) { analyzer }
    }

    suspend fun analyze(sentences: List<String>, splits: Set<String>): List<VocabWord> =
        withContext(thread) { analyzer.analyze(sentences, splits) }

    suspend fun jmdictDate(): String = withContext(thread) { dictionary.jmdictDate() }
}

class AndroidDictionaryDatabase private constructor(private val database: SQLiteDatabase) : DictionaryDatabase {

    override fun <T> query(sql: String, args: List<String>, read: (DictionaryDatabase.Row) -> T): List<T> =
        database.rawQuery(sql, args.toTypedArray()).use { cursor ->
            val row = CursorRow(cursor)
            buildList { while (cursor.moveToNext()) add(read(row)) }
        }

    private class CursorRow(private val cursor: Cursor) : DictionaryDatabase.Row {
        override fun string(column: Int): String = cursor.getString(column)
        override fun intOrNull(column: Int): Int? = if (cursor.isNull(column)) null else cursor.getInt(column)
    }

    companion object {
        /** SQLite cannot read inside the APK, so the first start after an install or update unpacks it. */
        fun open(context: Context): AndroidDictionaryDatabase {
            val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            val folder = File(context.noBackupFilesDir, "dictionary")
            val file = File(folder, "jmdict-${Dictionary.SCHEMA_VERSION}-$installed.db")
            if (!file.exists()) {
                folder.deleteRecursively()
                folder.mkdirs()
                val partial = File(folder, "partial")
                GZIPInputStream(context.assets.open("jmdict.bin")).use { input ->
                    partial.outputStream().use { input.copyTo(it, 1 shl 16) }
                }
                check(partial.renameTo(file)) { "Could not create ${file.name}" }
            }
            val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            return AndroidDictionaryDatabase(SQLiteDatabase.openDatabase(file.path, null, flags))
        }
    }
}
