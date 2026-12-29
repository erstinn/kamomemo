package io.github.erstinn.kamomemo

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
    fun `the pinned host key belongs to one host and port`() = runTest {
        val target = SshTarget("arch.local", 22, "me")
        val key = HostKey("ssh-ed25519", "AAAA")
        test.settings.setTarget(target)
        test.settings.pin(target, key)
        assertEquals(key, test.settings.settings.first().hostKey)
        test.settings.setTarget(target.copy(user = "you"))
        assertEquals(key, test.settings.settings.first().hostKey)
        test.settings.setTarget(target.copy(port = 2222))
        assertNull(test.settings.settings.first().hostKey)
        test.settings.setTarget(target.copy(host = "other.local"))
        assertNull(test.settings.settings.first().hostKey)
    }
}
