package io.github.erstinn.kamomemo

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.data.Computer
import io.github.erstinn.kamomemo.data.ComputerSystem
import io.github.erstinn.kamomemo.data.KamoDatabase
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanRepositoryTest {
    private val test = TestServices(ApplicationProvider.getApplicationContext())
    private val scans = test.scans

    private suspend fun save(text: String): Long {
        val id = scans.save(text, byteArrayOf(1, 2, 3))
        scans.indexWords(id, test.services.vocabulary.analyze(SentenceSplitter.split(text), emptySet()))
        return id
    }

    private suspend fun found(query: String) = scans.search(query).first().map { it.scan.id }

    @Test
    fun `finds scans by text, dictionary form and reading`() = runTest {
        val school = save("昨日、学校へ行った。")
        val bank = save("口座振替の手続き 100%完了_済")
        assertEquals(listOf(bank, school), found(""))
        assertEquals(listOf(school), found("行った"))
        assertEquals(listOf(school), found("行く"))
        assertEquals(listOf(school), found("がっこう"))
        assertEquals(listOf(bank), found("コウザフリカエ"))
        assertEquals(emptyList<Long>(), found("猫"))
        // % and _ are ordinary characters here.
        assertEquals(listOf(bank), found("%"))
        assertEquals(listOf(bank), found("_"))
        assertEquals(listOf(bank), found(" 100% "))
    }

    @Test
    fun `a copied word keeps its sentence, even after the text is edited`() = runTest {
        val id = save("昨日、学校へ行った。楽しかった。")
        val word = test.services.vocabulary.analyze(listOf("昨日、学校へ行った。"), emptySet()).first { it.form == "行く" }
        scans.recordCopy(id, word, "昨日、学校へ行った。")
        scans.recordCopy(id, word, "昨日、学校へ行った。")
        scans.setText(id, "まったく違う文。")
        val copied = scans.search("行く").first().single().copied.single()
        assertEquals("行く", copied.form)
        assertEquals("いく", copied.reading)
        assertEquals("昨日、学校へ行った。", copied.sentence)
    }

    @Test
    fun `deleting a scan deletes everything that belongs to it`() = runTest {
        val id = save("学校へ行った。")
        val other = save("猫がいる。")
        val word = test.services.vocabulary.analyze(listOf("学校へ行った。"), emptySet()).first()
        scans.recordCopy(id, word, "学校へ行った。")
        assertNotNull(scans.image(id))
        scans.delete(id)
        assertNull(scans.image(id))
        assertTrue(scans.copiedKeys(id).first().isEmpty())
        assertEquals(listOf(other), found(""))
        scans.deleteAll()
        assertTrue(found("").isEmpty())
    }

    @Test
    fun `indexing a scan that was just deleted does nothing`() = runTest {
        val id = save("猫がいる。")
        scans.delete(id)
        scans.indexWords(id, test.services.vocabulary.analyze(listOf("猫がいる。"), emptySet()))
        assertTrue(found("猫").isEmpty())
    }

    @Test
    fun `scans of the first version are kept`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("old.db").apply { parentFile?.mkdirs() }
        val schema = JSONObject(File(checkNotNull(System.getProperty("kamomemo.schemas")), "1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val tables = schema.getJSONArray("entities").let { all -> List(all.length()) { all.getJSONObject(it) } }
            for (table in tables) {
                val indices = table.optJSONArray("indices").let { all -> List(all?.length() ?: 0) { all!!.getJSONObject(it) } }
                for (it in listOf(table) + indices) old.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
            }
            old.execSQL("INSERT INTO scan (text, createdAt, splits) VALUES ('学校へ行った。', 5, '口座振替')")
            old.version = 1
        }
        val database = Room.databaseBuilder(context, KamoDatabase::class.java, "old.db").build()
        val scan = checkNotNull(database.scans().observe(1).first())
        assertEquals("学校へ行った。", scan.text)
        assertEquals(setOf("口座振替"), scan.splitSet)
        assertTrue(scan.correctionList.isEmpty())
        database.close()
    }

    @Test
    fun `corrections are kept with a scan`() = runTest {
        val corrections = listOf(Correction(0, 'タ', '夕'), Correction(12, 'ロ', '口'))
        val id = scans.save("夕方に家に帰る。もう一口。", byteArrayOf(1), corrections)
        assertEquals(corrections, scans.observe(id).first()?.correctionList)
        scans.setText(id, "夕方。", corrections.take(1))
        assertEquals(corrections.take(1), scans.observe(id).first()?.correctionList)
    }

    private suspend fun computers() = test.settings.settings.first().computers

    @Test
    fun `the pinned host key belongs to one host and port`() = runTest {
        val target = SshTarget("arch.local", 22, "me")
        val key = HostKey("ssh-ed25519", "AAAA")
        suspend fun pinnedFor(target: SshTarget): HostKey? {
            test.settings.changeComputer(1) { it.copy(target = target) }
            return computers().single().hostKey
        }
        assertNull(pinnedFor(target))
        test.settings.changeComputer(1) { it.pin(target, key) }
        assertEquals(key, pinnedFor(target))
        assertEquals(key, pinnedFor(target.copy(user = "you")))
        assertNull(pinnedFor(target.copy(port = 2222)))
        assertNull(pinnedFor(target.copy(host = "other.local")))
        assertEquals(key, pinnedFor(target))
        test.settings.changeComputer(1) { it.unpin() }
        assertNull(pinnedFor(target))
    }

    @Test
    fun `the one computer of earlier versions is kept`() = runTest {
        assertEquals(listOf(Computer(1, ComputerSystem.LINUX)), computers())
        test.stored.edit {
            it[stringPreferencesKey("ssh_host")] = "arch.local"
            it[intPreferencesKey("ssh_port")] = 2222
            it[stringPreferencesKey("ssh_user")] = "me"
            it[stringPreferencesKey("ssh_host_key")] = "ssh-ed25519 AAAA"
            it[stringPreferencesKey("ssh_host_key_owner")] = "arch.local:2222"
        }
        val before = computers().single()
        assertEquals("Arch", before.name)
        assertEquals(SshTarget("arch.local", 2222, "me"), before.target)
        assertEquals(HostKey("ssh-ed25519", "AAAA"), before.hostKey)
        test.settings.addComputer(ComputerSystem.WINDOWS)
        assertEquals(listOf(before, Computer(2, ComputerSystem.WINDOWS)), computers())
    }

    @Test
    fun `computers are added, renamed, chosen and removed`() = runTest {
        val mac = test.settings.addComputer(ComputerSystem.MAC)
        val other = test.settings.addComputer(ComputerSystem.MAC)
        assertEquals(listOf("Arch", "MacBook", "MacBook 2"), computers().map { it.name })
        // The first one is not set up, so it is not in the way.
        test.settings.changeComputer(mac) { it.copy(target = SshTarget("mac.local", 22, "me")) }
        assertEquals(mac, test.settings.settings.first().computer?.id)
        test.settings.chooseComputer(other)
        assertEquals(other, test.settings.settings.first().computer?.id)

        test.settings.changeComputer(mac) { it.withSystem(ComputerSystem.WINDOWS) }
        assertEquals("Windows", computers()[1].name)
        test.settings.changeComputer(mac) { it.copy(name = "Tab\tand\nline 机").withSystem(ComputerSystem.MAC) }
        assertEquals("Tabandline 机", computers()[1].name)

        listOf(1, mac, other).forEach { test.settings.removeComputer(it) }
        assertTrue(computers().isEmpty())
        assertNull(test.settings.settings.first().computer)
        test.settings.addComputer(ComputerSystem.LINUX)
        assertEquals("Arch", computers().single().name)
    }
}
