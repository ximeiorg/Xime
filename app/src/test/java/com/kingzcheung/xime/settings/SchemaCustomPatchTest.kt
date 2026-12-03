package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SchemaCustomPatchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val imported = SchemaCustomPatch.IMPORTED_DICTS
    private val t9 = SchemaCustomPatch.T9

    @Test
    fun `upsert creates block under patch and keeps other keys`() {
        val file = tmp.newFile("t9_pinyin.custom.yaml")
        file.writeText("patch:\n  menu/page_size: 7\n")

        val changed = SchemaCustomPatch.upsert(file, imported, "  \"translator/packs/+\":\n    - a\n")

        assertTrue(changed)
        val text = file.readText()
        assertTrue(text.contains("# >>> xime-imported-dicts"))
        assertTrue(text.contains("\"translator/packs/+\":"))
        assertTrue(text.contains("    - a"))
        assertTrue(text.contains("menu/page_size: 7"))
    }

    @Test
    fun `upsert is a no-op when body is unchanged`() {
        val file = tmp.newFile("a.custom.yaml")
        val body = "  \"translator/packs/+\":\n    - a\n"
        assertTrue(SchemaCustomPatch.upsert(file, imported, body))
        val before = file.readText()

        assertFalse(SchemaCustomPatch.upsert(file, imported, body))
        assertEquals(before, file.readText())
    }

    @Test
    fun `two blocks coexist and do not clobber each other`() {
        // 协议核心：各写各的块，互不影响（issue #1369 的成因就是互相删）
        val file = tmp.newFile("wanxiang_t9.custom.yaml")
        SchemaCustomPatch.upsert(file, imported, "  \"translator/packs/+\":\n    - a\n")
        SchemaCustomPatch.upsert(file, t9, "  \"engine/processors/@before 0\": t9_processor\n")

        val text = file.readText()
        assertTrue(text.contains("# >>> xime-imported-dicts"))
        assertTrue(text.contains("    - a"))
        assertTrue(text.contains("# >>> xime:t9"))
        assertTrue(text.contains("t9_processor"))
    }

    @Test
    fun `removing one block keeps the other`() {
        val file = tmp.newFile("a.custom.yaml")
        SchemaCustomPatch.upsert(file, imported, "  \"translator/packs/+\":\n    - a\n")
        SchemaCustomPatch.upsert(file, t9, "  \"engine/processors/@before 0\": t9_processor\n")

        SchemaCustomPatch.upsert(file, imported, "")

        val text = file.readText()
        assertFalse(text.contains("xime-imported-dicts"))
        assertTrue(text.contains("t9_processor"))
    }

    @Test
    fun `readBlock returns body without markers`() {
        val body = "  \"translator/packs/+\":\n    - a\n"
        val text = SchemaCustomPatch.replaceBlock("patch:\n  menu/page_size: 7\n", imported, body)
        val read = SchemaCustomPatch.readBlock(text, imported)
        assertTrue(read!!.contains("\"translator/packs/+\":"))
        assertFalse(read.contains("xime-imported-dicts"))
        assertNull(SchemaCustomPatch.readBlock("patch:\n  a: 1\n", imported))
    }

    @Test
    fun `write with blank content deletes file`() {
        val file = tmp.newFile("b.custom.yaml")
        file.writeText("patch:\n")
        SchemaCustomPatch.write(file, "")
        assertFalse(file.exists())
    }

    @Test
    fun `upsert into inline empty patch expands it`() {
        val file = tmp.newFile("c.custom.yaml")
        file.writeText("patch: {}\n")
        SchemaCustomPatch.upsert(file, imported, "  \"translator/packs/+\":\n    - a\n")
        val text = file.readText()
        assertFalse(text.contains("{}"))
        assertTrue(text.contains("\"translator/packs/+\":"))
    }
}
