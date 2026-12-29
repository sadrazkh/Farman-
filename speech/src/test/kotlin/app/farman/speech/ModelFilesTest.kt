package app.farman.speech

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private val content = ByteArray(300_000) { (it * 31).toByte() }
    private val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(content) } }.toByteArray()
    private val model = ModelAsset("asr/m.gzip", "m", "1", content.size.toLong())
    private val dir by lazy { File(folder.root, "asr") }
    private var opened = 0
    private fun files(bytes: ByteArray = packed) = ModelFiles(dir) { opened++; bytes.inputStream() }

    @Test fun `unpacks once`() {
        assertArrayEquals(content, files().unpack(listOf(model)).single().readBytes())
        files().unpack(listOf(model))
        assertEquals(1, opened)
    }

    @Test fun `a file cut short is unpacked again`() {
        dir.mkdirs()
        File(dir, model.fileName).writeBytes(content.copyOf(1000))
        assertArrayEquals(content, files().unpack(listOf(model)).single().readBytes())
    }

    @Test fun `leftovers and earlier versions are removed`() {
        dir.mkdirs()
        File(dir, "${model.fileName}.tmp").writeBytes(content.copyOf(1000))
        File(dir, "m-0").writeBytes(content)
        files().unpack(listOf(model))
        assertEquals(listOf(model.fileName), dir.list()!!.toList())
    }

    @Test fun `a damaged asset leaves no file behind`() {
        assertThrows(IOException::class.java) { files(packed.copyOf(packed.size / 2)).unpack(listOf(model)) }
        val changed = packed.clone().also { it[it.size - 8]++ } // the CRC
        assertThrows(IOException::class.java) { files(changed).unpack(listOf(model)) }
        assertThrows(IOException::class.java) { files().unpack(listOf(model.copy(size = 5))) }
        assertTrue(dir.list()!!.isEmpty())
    }

    /** The sizes written in the code are those of the shipped assets. */
    @Test fun `shipped models match their description`() {
        for (m in listOf(ASR_MODEL, VAD_MODEL)) {
            val files = ModelFiles(dir) { File("src/main/assets", it).inputStream() }
            assertEquals(m.size, files.unpack(listOf(m)).single().length())
        }
    }
}
