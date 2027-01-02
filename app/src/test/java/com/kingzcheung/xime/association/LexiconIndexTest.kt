package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LexiconIndexTest {

    @Test
    fun `dict yaml parses columns and filters single char comments tombstones`() {
        val text = """
            # comment
            ---
            name: demo
            columns:
              - text
              - code
              - weight
            ...
            中国	zg	1000
            单	d	999
            # 注释
            你好	nh	-1
            人民	rm	10
        """.trimIndent()
        val builder = LexiconBuilder()
        builder.addDictText(text)
        val index = builder.build("pinyin_simp", "sig")

        val zhong = index.lookup('中')
        assertEquals(listOf("中国"), zhong.map { it.text })
        // 单字被过滤，负数频率 tombstone 被跳过
        assertTrue(index.lookup('单').isEmpty())
        assertTrue(index.lookup('你').isEmpty())
        assertEquals(listOf("人民"), index.lookup('人').map { it.text })
    }

    @Test
    fun `dict yaml respects custom columns order`() {
        val text = """
            columns: [code, text, weight]
            ...
            zg	中国	100
            rm	人民	10
        """.trimIndent()
        val builder = LexiconBuilder()
        builder.addDictText(text)
        val index = builder.build("s", "sig")
        assertEquals(listOf("中国"), index.lookup('中').map { it.text })
        assertEquals(listOf("人民"), index.lookup('人').map { it.text })
    }

    @Test
    fun `dict yaml sorts by weight descending`() {
        val text = """
            ...
            中国	zg	1
            中文	zw	100
            中餐	zc	10000
        """.trimIndent()
        val builder = LexiconBuilder()
        builder.addDictText(text)
        val index = builder.build("s", "sig")
        assertEquals(listOf("中餐", "中文", "中国"), index.lookup('中').map { it.text })
    }

    @Test
    fun `collectDictNames follows import_tables recursively and dedups cycles`() {
        val headers = mapOf(
            "main" to "import_tables:\n  - base\n...\n",
            "base" to "import_tables: [sub, main]\n...\n",
            "sub" to "name: sub\n...\n",
        )
        val names = LexiconIndex.collectDictNames("main", listOf("base")) { headers[it] }
        assertEquals(listOf("main", "base", "sub"), names)
    }

    @Test
    fun `userdb code table applies bonus and skips tombstones`() {
        val builder = LexiconBuilder()
        builder.addCodeTable("中国\tzg\t1\n删除\tsc\t-1\n", LexiconIndex.USER_WORD_BONUS)
        val index = builder.build("s", "sig")
        val entry = index.lookup('中').single()
        assertEquals("中国", entry.text)
        assertEquals(LexiconIndex.scoreFor(1.0, LexiconIndex.USER_WORD_BONUS), entry.score, 1e-6f)
        assertTrue(index.lookup('删').isEmpty())
    }

    @Test
    fun `custom phrase applies half bonus`() {
        val builder = LexiconBuilder()
        builder.addCodeTableLine("快捷短语\tkjd\t", LexiconIndex.CUSTOM_PHRASE_BONUS)
        val entry = builder.build("s", "sig").lookup('快').single()
        assertEquals(0.5f, entry.score, 1e-6f)
    }

    @Test
    fun `same word from multiple sources keeps higher score`() {
        val builder = LexiconBuilder()
        builder.add("中国", 1, 0f)
        val low = LexiconIndex.scoreFor(1.0, 0f)
        builder.add("中国", 1, LexiconIndex.USER_WORD_BONUS)
        val high = LexiconIndex.scoreFor(1.0, LexiconIndex.USER_WORD_BONUS)
        assertTrue(high > low)
        val score = builder.build("s", "sig").lookup('中').single().score
        assertEquals(high, score, 1e-6f)
    }

    @Test
    fun `bucket keeps at most 24 top entries`() {
        val builder = LexiconBuilder()
        for (i in 1..30) {
            builder.add("中$i", i.toDouble(), 0f)
        }
        val bucket = builder.build("s", "sig").lookup('中', limit = 100)
        assertEquals(24, bucket.size)
        assertEquals("中30", bucket.first().text)
        assertFalse(bucket.any { it.text == "中1" })
    }

    @Test
    fun `cache json roundtrip and version check`() {
        val builder = LexiconBuilder()
        builder.addDictText("...\n中国\tzg\t100\n人民\trm\t10\n")
        val index = builder.build("pinyin_simp", "sig-1")
        val json = index.toJson()
        val parsed = LexiconIndex.fromJson(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.matches("pinyin_simp", "sig-1"))
        assertFalse(parsed.matches("other", "sig-1"))
        assertFalse(parsed.matches("pinyin_simp", "sig-2"))
        assertEquals(index.lookup('中'), parsed.lookup('中'))

        val wrongVersion = json.replace("\"version\":1", "\"version\":999")
        assertNull(LexiconIndex.fromJson(wrongVersion))
        assertNull(LexiconIndex.fromJson("not json"))
    }

    @Test
    fun `custom yaml packs parsed from replace and append keys`() {
        val text = """
            patch:
              "translator/packs":
                - xime_import_a
                - xime_import_b
              "translator/packs/+":
                - xime_import_c
        """.trimIndent()
        assertEquals(
            listOf("xime_import_a", "xime_import_b", "xime_import_c"),
            LocalLexiconAssociation.parseCustomPacks(text),
        )
    }

    @Test
    fun `invalid words and empty inputs are ignored`() {
        val builder = LexiconBuilder()
        builder.addScore("单", 1f)
        builder.addScore("含 空格", 1f)
        builder.addScore("", 1f)
        assertTrue(builder.build("s", "sig").lookup('单').isEmpty())
        assertNull(LexiconIndex.lastCharKey(""))
    }

    @Test
    fun `local lexicon strips leading overlap before display`() {
        assertEquals("度", LexiconIndex.stripLeadingOverlap("百度", "百"))
        assertEquals("分之", LexiconIndex.stripLeadingOverlap("百分之", "百"))
        assertEquals("百度", LexiconIndex.stripLeadingOverlap("百度", "你"))
        assertEquals("国", LexiconIndex.stripLeadingOverlap("中国", "中"))
    }
}
