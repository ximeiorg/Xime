package com.kingzcheung.xime.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyllableFormsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `plain strips tone marks the same way rime algebra does`() {
        assertEquals("dan", SyllableForms.plain("dàn"))
        assertEquals("lv", SyllableForms.plain("lǜ"))
        assertEquals("n", SyllableForms.plain("ǹ"))
        assertEquals("ba", SyllableForms.plain("ba"))
    }

    @Test
    fun `rewriteCode maps each syllable and keeps unknown ones`() {
        val forms = mapOf("dan" to "dàn", "xing" to "xìng")
        assertEquals("ba dàn xìng", SyllableForms.rewriteCode("ba dan xing", forms))
        // 已经带调的音节按 plain 归一再映射，结果稳定
        assertEquals("ba dàn xìng", SyllableForms.rewriteCode("ba dàn xìng", forms))
        // 未收录的音节原样保留，已收录的照常改写
        assertEquals("wo dàn", SyllableForms.rewriteCode("wo dan", forms))
    }

    @Test
    fun `parseDictionaryName reads translator dictionary`() {
        val schema = """
            schema:
              schema_id: wanxiang_t9
            translator:
              dictionary: wanxiang_lite
              prism: wanxiang_t9
            speller:
              alphabet: abc
        """.trimIndent()
        assertEquals("wanxiang_lite", SyllableForms.parseDictionaryName(schema))
        assertNull(SyllableForms.parseDictionaryName("speller:\n  alphabet: abc\n"))
    }

    @Test
    fun `resolve follows import_tables and prefers the scheme syllable form`() {
        val rimeDir = tmp.newFolder("rime")
        File(rimeDir, "t.schema.yaml").writeText(
            """
            translator:
              dictionary: main
            """.trimIndent(),
        )
        File(rimeDir, "main.dict.yaml").writeText(
            """
            # Rime dictionary
            ---
            name: main
            version: "1"
            import_tables:
              - sub/zi
            ...
            爱	ài	62398
            """.trimIndent(),
        )
        File(rimeDir, "sub").mkdirs()
        File(rimeDir, "sub/zi.dict.yaml").writeText(
            """
            # Rime dictionary
            ---
            name: zi
            version: "1"
            ...
            蛋	dàn	42794
            啊	a	1
            """.trimIndent(),
        )

        val forms = SyllableForms.resolve(rimeDir, "t", listOf("dan", "ai", "a"))

        assertEquals("dàn", forms["dan"])
        assertEquals("ài", forms["ai"])
        assertEquals("a", forms["a"])
    }

    @Test
    fun `resolve returns empty for plain scheme`() {
        val rimeDir = tmp.newFolder("plain")
        File(rimeDir, "p.schema.yaml").writeText("translator:\n  dictionary: p\n")
        File(rimeDir, "p.dict.yaml").writeText(
            """
            ---
            name: p
            ...
            蛋	dan	1
            """.trimIndent(),
        )
        val forms = SyllableForms.resolve(rimeDir, "p", listOf("dan"))
        assertEquals("dan", forms["dan"])
    }

    @Test
    fun `normalizeDictFile rewrites codes in place`() {
        val rimeDir = tmp.newFolder("norm")
        File(rimeDir, "w.schema.yaml").writeText("translator:\n  dictionary: w\n")
        File(rimeDir, "w.dict.yaml").writeText(
            """
            ---
            name: w
            ...
            蛋	dàn	1
            巴旦杏	ba dan xing	1
            """.trimIndent(),
        )
        val dict = File(rimeDir, "xime_import_test.dict.yaml")
        dict.writeText(
            """
            # Rime dictionary
            ---
            name: xime_import_test
            version: "1"
            ...
            巴旦杏	ba dan xing	1
            """.trimIndent(),
        )

        val changed = SyllableForms.normalizeDictFile(rimeDir, "w", dict)

        assertEquals(1, changed)
        val text = dict.readText()
        assertTrue(text.contains("巴旦杏\tba dàn xing\t1"))
    }
}
