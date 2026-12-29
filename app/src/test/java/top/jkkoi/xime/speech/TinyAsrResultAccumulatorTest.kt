package top.jkkoi.xime.speech

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TinyAsrResultAccumulatorTest {
    private val result = TinyAsrResultAccumulator()

    @Test
    fun `后续预览替换草稿而不是追加，停顿不会提前结束`() {
        val first = """[{"type":"partial","open":[{"text":"你"}],"tail":[{"text":"好","join":true}]}]"""
        assertEquals("你好", result.partial(first))
        assertNull(result.partial(first))
        assertNull(result.partial("[]"))
        assertNull(result.partial("""[{"type":"eou","at":1.2,"p":0.91}]"""))
        assertEquals("你好，世界", result.partial("""[
            {"type":"commit","words":[{"text":"你好，"}]},
            {"type":"partial","open":[],"tail":[{"text":"世界","join":true}]}
        ]"""))
        assertEquals("你好，世界！", result.finish("""[
            {"type":"commit","words":[{"text":"世界！","join":true}]},
            {"type":"partial","open":[],"tail":[]}
        ]"""))
    }

    @Test
    fun `join 控制中英文空格且 replace 覆盖之前的全部句子`() {
        assertEquals("我用 TinyASR today", result.partial("""[
            {"type":"commit","words":[{"text":"我用"}]},
            {"type":"partial","open":[{"text":"Tiny"},{"text":"ASR","join":true}],"tail":[{"text":"today"}]}
        ]"""))
        assertEquals("今天试用 TinyASR。", result.finish("""[
            {"type":"replace","words":[{"text":"今天试用"},{"text":"TinyASR"},{"text":"。","join":true}]}
        ]"""))
    }

    @Test
    fun `草稿可被撤回且不会成为最终结果`() {
        val preview = """[{"type":"partial","open":[],"tail":[{"text":"暂定"}]}]"""
        assertEquals("暂定", result.partial(preview))
        assertEquals("", result.partial("""[{"type":"partial","open":[],"tail":[]}]"""))
        result.partial(preview)
        assertEquals("", result.finish("[]"))
    }

    @Test
    fun `空尾包保留已经确认的文本`() {
        assertEquals("完成", result.partial("""[{"type":"commit","words":[{"text":"完成"}]}]"""))
        assertEquals("完成", result.finish("[]"))
    }

    @Test
    fun `拒绝损坏或不支持的事件`() {
        assertThrows(JSONException::class.java) { result.partial("[") }
        assertThrows(JSONException::class.java) { result.finish("""[{"type":"commit"}]""") }
        assertThrows(IllegalStateException::class.java) { result.partial("""[{"type":"unknown"}]""") }
    }
}
