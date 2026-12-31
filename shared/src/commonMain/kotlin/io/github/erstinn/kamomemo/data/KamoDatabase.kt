package io.github.erstinn.kamomemo.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction
import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.correction.correctionsIn
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "scan")
data class Scan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Wrapped lines are already rejoined, so every newline is a real break. */
    val text: String,
    val createdAt: Long,
    /** The compounds the user split in this scan, one per line. */
    val splits: String = "",
    /** The characters that were probably misread, whether they have been changed in [text] or not. */
    @ColumnInfo(defaultValue = "") val corrections: String = "",
) {
    val splitSet: Set<String> get() = splits.split('\n').filterTo(mutableSetOf()) { it.isNotEmpty() }
    val correctionList: List<Correction> get() = correctionsIn(corrections)
}

/** In a table of its own so that listing scans does not load the pictures. */
@Entity(
    tableName = "scan_image",
    foreignKeys = [ForeignKey(Scan::class, ["id"], ["scanId"], onDelete = ForeignKey.CASCADE)],
)
class ScanImage(@PrimaryKey val scanId: Long, val jpeg: ByteArray)

/** Every word found in a scan, so that searching for 行く finds 行った. */
@Entity(
    tableName = "scan_word",
    primaryKeys = ["scanId", "form"],
    foreignKeys = [ForeignKey(Scan::class, ["id"], ["scanId"], onDelete = ForeignKey.CASCADE)],
)
data class ScanWord(val scanId: Long, val form: String, val reading: String)

/** A word the user copied, with the sentence it came from. */
@Entity(
    tableName = "copied_word",
    primaryKeys = ["scanId", "wordKey", "sentence"],
    foreignKeys = [ForeignKey(Scan::class, ["id"], ["scanId"], onDelete = ForeignKey.CASCADE)],
)
data class CopiedWord(
    val scanId: Long,
    val wordKey: String,
    val sentence: String,
    val form: String,
    val reading: String?,
    val copiedAt: Long,
)

@Entity(tableName = "known_word", indices = [Index("addedAt")])
data class KnownWord(@PrimaryKey val wordKey: String, val form: String, val reading: String?, val addedAt: Long)

data class ScanWithWords(
    @Embedded val scan: Scan,
    @Relation(parentColumn = "id", entityColumn = "scanId") val copied: List<CopiedWord>,
)

@Dao
interface ScanDao {
    @Insert
    suspend fun insert(scan: Scan): Long

    @Insert
    suspend fun insert(image: ScanImage)

    @Transaction
    suspend fun insert(scan: Scan, jpeg: ByteArray): Long {
        val id = insert(scan)
        insert(ScanImage(id, jpeg))
        return id
    }

    @Query("SELECT * FROM scan WHERE id = :id")
    fun observe(id: Long): Flow<Scan?>

    @Query("SELECT jpeg FROM scan_image WHERE scanId = :id")
    suspend fun image(id: Long): ByteArray?

    @Query("UPDATE scan SET text = :text, corrections = :corrections WHERE id = :id")
    suspend fun setText(id: Long, text: String, corrections: String)

    @Query("UPDATE scan SET splits = :splits WHERE id = :id")
    suspend fun setSplits(id: Long, splits: String)

    @Query("DELETE FROM scan WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM scan")
    suspend fun deleteAll()

    @Query("DELETE FROM scan_word WHERE scanId = :id")
    suspend fun deleteWords(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWords(words: List<ScanWord>)

    @Query("SELECT EXISTS (SELECT 1 FROM scan WHERE id = :id)")
    suspend fun exists(id: Long): Boolean

    /** The scan may have been deleted while its words were being looked up. */
    @Transaction
    suspend fun replaceWords(id: Long, words: List<ScanWord>) {
        if (!exists(id)) return
        deleteWords(id)
        insertWords(words)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(word: CopiedWord)

    @Query("SELECT wordKey FROM copied_word WHERE scanId = :id")
    fun copiedKeys(id: Long): Flow<List<String>>

    /**
     * Scans whose text or words contain [like], newest first. [like] and [kana] are LIKE patterns
     * with \ as the escape character; [kana] is matched against readings.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM scan
        WHERE text LIKE :like ESCAPE '\'
           OR id IN (SELECT scanId FROM scan_word WHERE form LIKE :like ESCAPE '\' OR reading LIKE :kana ESCAPE '\')
           OR id IN (SELECT scanId FROM copied_word WHERE form LIKE :like ESCAPE '\' OR reading LIKE :kana ESCAPE '\')
        ORDER BY createdAt DESC, id DESC
        """,
    )
    fun search(like: String, kana: String): Flow<List<ScanWithWords>>
}

@Dao
interface KnownWordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(word: KnownWord)

    @Query("DELETE FROM known_word WHERE wordKey = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM known_word ORDER BY addedAt DESC")
    fun all(): Flow<List<KnownWord>>
}

@Database(
    entities = [Scan::class, ScanImage::class, ScanWord::class, CopiedWord::class, KnownWord::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ConstructedBy(KamoDatabaseConstructor::class)
abstract class KamoDatabase : RoomDatabase() {
    abstract fun scans(): ScanDao
    abstract fun knownWords(): KnownWordDao
}

/** Written by Room for each platform. */
@Suppress("KotlinNoActualForExpect")
expect object KamoDatabaseConstructor : RoomDatabaseConstructor<KamoDatabase> {
    override fun initialize(): KamoDatabase
}
