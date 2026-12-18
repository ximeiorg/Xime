package com.kingzcheung.xime.dictionary

import com.kingzcheung.xime.settings.DictEntry
import com.kingzcheung.xime.settings.DictionaryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportedDictManagerTest {

    @Test
    fun `buildDictYaml writes rime header and entries`() {
        val text = ImportedDictManager.buildDictYaml(
            id = "xime_import_ab12cd34",
            entries = listOf(
                DictEntry("你好", "ni hao", 1),
                DictEntry("中国", "zhong guo", null),
            ),
        )

        assertTrue(text.contains("name: xime_import_ab12cd34"))
        assertTrue(text.contains("sort: by_weight"))
        assertTrue(text.contains("你好\tni hao\t1"))
        assertTrue(text.contains("中国\tzhong guo\n"))

        val parsed = DictionaryHelper.parseDictEntries(text)
        assertEquals(2, parsed.size)
        assertEquals("你好", parsed[0].word)
        assertEquals("ni hao", parsed[0].code)
    }

    @Test
    fun `real errenzhuan scel generates a complete rime dict`() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("scel/errenzhuan.scel")!!
            .use { it.readBytes() }
        val parsed = com.kingzcheung.xime.lexicon.SogouScelLexiconParser
            .parse("二人转词汇大全.scel", bytes)
        val entries = parsed.entries.map { DictEntry(it.word, it.code, it.weight) }
        val text = ImportedDictManager.buildDictYaml("xime_import_real_test", entries)

        assertTrue(text.contains("name: xime_import_real_test"))
        assertTrue(text.contains("矮子步\tai zi bu\t1"))

        val roundTrip = DictionaryHelper.parseDictEntries(text)
        assertEquals(2615, roundTrip.size)
        assertEquals("矮子步", roundTrip.first().word)
        assertEquals("ai zi bu", roundTrip.first().code)
        assertEquals("坐中央", roundTrip.last().word)
        assertEquals("zuo zhong yang", roundTrip.last().code)
    }

    @Test
    fun `upsert creates patch block when missing`() {
        val result = ImportedDictManager.upsertManagedPackBlock(
            original = "patch:\n  menu/page_size: 7\n",
            namespace = "translator",
            packNames = listOf("xime_import_ab12cd34"),
        )

        assertTrue(result.contains("\"translator/packs/+\":"))
        assertTrue(result.contains("    - xime_import_ab12cd34"))
        assertTrue(result.contains("menu/page_size: 7"))
    }

    @Test
    fun `upsert replaces inline empty patch`() {
        val result = ImportedDictManager.upsertManagedPackBlock(
            original = "patch: {}\n",
            namespace = "translator",
            packNames = listOf("xime_import_ab12cd34"),
        )

        assertTrue(result.startsWith("patch:\n"))
        assertTrue(result.contains("    - xime_import_ab12cd34"))
        assertFalse(result.contains("{}"))
    }

    @Test
    fun `upsert is idempotent and keeps user content`() {
        val first = ImportedDictManager.upsertManagedPackBlock(
            original = "patch:\n  menu/page_size: 7\n",
            namespace = "translator",
            packNames = listOf("xime_import_ab12cd34"),
        )
        val second = ImportedDictManager.upsertManagedPackBlock(
            original = first,
            namespace = "translator",
            packNames = listOf("xime_import_ab12cd34", "xime_import_ff00aa11"),
        )

        assertEquals(1, Regex("translator/packs/\\+").findAll(second).count())
        assertTrue(second.contains("- xime_import_ab12cd34"))
        assertTrue(second.contains("- xime_import_ff00aa11"))
        assertTrue(second.contains("menu/page_size: 7"))
    }

    @Test
    fun `removing managed block restores original patch`() {
        val original = "patch:\n  menu/page_size: 7\n"
        val withBlock = ImportedDictManager.upsertManagedPackBlock(
            original = original,
            namespace = "translator",
            packNames = listOf("xime_import_ab12cd34"),
        )
        val cleaned = ImportedDictManager.removeManagedBlock(withBlock)

        assertEquals(original.trimEnd(), cleaned)
        assertFalse(cleaned.contains("xime-imported-dicts"))
    }

    @Test
    fun `namespaced translator uses its own packs key`() {
        val result = ImportedDictManager.upsertManagedPackBlock(
            original = "",
            namespace = "my_translator",
            packNames = listOf("xime_import_ab12cd34"),
        )

        assertTrue(result.contains("\"my_translator/packs/+\":"))
        assertFalse(result.contains("\"translator/packs/+\""))
    }

    @Test
    fun `adopt merges third-party packs append block into ours`() {
        // 第三方 custom.yaml 自带同名 packs/+ 时，两个同名 YAML 键会互相覆盖，
        // 必须先收编进托管块再统一写一份。
        val text = "patch:\n" +
            "  \"translator/packs/+\":\n" +
            "    - third_party_dict\n" +
            "  menu/page_size: 7\n"

        val (cleaned, adopted) = ImportedDictManager.adoptOutsideAppendPacks(text, "translator")

        assertEquals(listOf("third_party_dict"), adopted)
        assertFalse(cleaned.contains("third_party_dict"))
        assertTrue(cleaned.contains("menu/page_size: 7"))
    }

    @Test
    fun `adopt ignores unrecognized inline form`() {
        val text = "patch:\n  \"translator/packs/+\": [third_party]\n"
        val (cleaned, adopted) = ImportedDictManager.adoptOutsideAppendPacks(text, "translator")
        assertEquals(emptyList<String>(), adopted)
        assertEquals(text, cleaned)
    }

    @Test
    fun `parsePacks reads list under translator section`() {
        val schema = """
            speller:
              alphabet: abc
            translator:
              dictionary: pinyin_simp
              packs:
                - user_simp
                - custom_pack
              preedit_format:
                - xform/a/b/
            other:
              packs:
                - ignored
        """.trimIndent()

        assertEquals(listOf("user_simp", "custom_pack"), ImportedDictManager.parsePacks(schema, "translator"))
        assertEquals(emptyList<String>(), ImportedDictManager.parsePacks(schema, "unknown"))
    }

    @Test
    fun `parsePacks stops at next top level section`() {
        val schema = """
            translator:
              packs:
                - a
            punctuator:
              packs:
                - b
        """.trimIndent()

        assertEquals(listOf("a"), ImportedDictManager.parsePacks(schema, "translator"))
    }

    @Test
    fun `replace mode overrides packs instead of appending`() {
        val original = """
            patch:
              # >>> xime-imported-dicts
              "translator/packs/+":
                - old
              # <<< xime-imported-dicts
        """.trimIndent() + "\n"
        val text = ImportedDictManager.upsertManagedPackBlock(
            original,
            "translator",
            listOf("xime_import_1"),
            replacePacks = true,
        )

        assertTrue(text.contains("\"translator/packs\":"))
        assertFalse(text.contains("\"translator/packs/+\":"))
        assertTrue(text.contains("- xime_import_1"))
        assertFalse(text.contains("- old"))
    }

    @Test
    fun `parseMainTranslator handles standard and namespaced translators`() {
        val standard = """
            engine:
              translators:
                - punct_translator
                - script_translator
        """.trimIndent()
        assertEquals(
            ImportedDictManager.TranslatorInfo("script_translator", "translator"),
            ImportedDictManager.parseMainTranslator(standard),
        )

        val namespaced = """
            engine:
              translators:
                - punct_translator
                - table_translator@custom
        """.trimIndent()
        assertEquals(
            ImportedDictManager.TranslatorInfo("table_translator", "custom"),
            ImportedDictManager.parseMainTranslator(namespaced),
        )

        assertNull(ImportedDictManager.parseMainTranslator("engine:\n  translators:\n    - punct_translator\n"))
    }

    @Test
    fun `activePackIds includes pending record and skips disabled or other namespace`() {
        val records = listOf(
            ImportedDictManager.ImportedDict(
                id = "xime_import_a",
                displayName = "a",
                entryCount = 1,
                attachedSchemas = listOf("pinyin_simp"),
                namespaces = mapOf("pinyin_simp" to "translator"),
                enabled = true,
            ),
            ImportedDictManager.ImportedDict(
                id = "xime_import_b",
                displayName = "b",
                entryCount = 1,
                attachedSchemas = listOf("pinyin_simp"),
                namespaces = mapOf("pinyin_simp" to "translator"),
                enabled = true,
            ),
            ImportedDictManager.ImportedDict(
                id = "xime_import_disabled",
                displayName = "c",
                entryCount = 1,
                attachedSchemas = listOf("pinyin_simp"),
                namespaces = mapOf("pinyin_simp" to "translator"),
                enabled = false,
            ),
            ImportedDictManager.ImportedDict(
                id = "xime_import_other_ns",
                displayName = "d",
                entryCount = 1,
                attachedSchemas = listOf("pinyin_simp"),
                namespaces = mapOf("pinyin_simp" to "custom"),
                enabled = true,
            ),
        )

        assertEquals(
            listOf("xime_import_a", "xime_import_b"),
            ImportedDictManager.activePackIds(records, "pinyin_simp", "translator"),
        )
    }

    @Test
    fun `t9 schema is importable when its main translator is script_translator`() {
        // issue #1369：内置拼音九键的 translators 也是 script_translator，
        // 旧版按 id 前缀排除导致它无法挂载导入词库。
        val t9Schema = """
            engine:
              translators:
                - t9_date_translator
                - punct_translator
                - script_translator
        """.trimIndent()
        assertTrue(ImportedDictManager.isPinyinSchema("t9_pinyin", t9Schema))
        assertTrue(ImportedDictManager.isPinyinSchema("wanxiang_t9", t9Schema))

        val tableSchema = """
            engine:
              translators:
                - punct_translator
                - table_translator
        """.trimIndent()
        assertFalse(ImportedDictManager.isPinyinSchema("t9_wubi", tableSchema))
        assertFalse(ImportedDictManager.isPinyinSchema("handwriting", t9Schema))
        assertFalse(ImportedDictManager.isPinyinSchema("t9_pinyin", null))
    }

}
