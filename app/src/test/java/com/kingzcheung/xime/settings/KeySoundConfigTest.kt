package com.kingzcheung.xime.settings

import com.kingzcheung.xime.keyboard.GestureAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class KeySoundConfigTest {

    @Test
    fun `sound 字段按键解析并与手势合并`() {
        val default = """
            keyboard:
              qwerty:
                keys:
                  q: { tap: "q", swipe_up: { value: "1" }, width: 1.2 }
                  a: { tap: "a" }
        """.trimIndent()
        val custom = """
            keyboard:
              qwerty:
                keys:
                  q: { sound: " sounds/piano/c4.wav " }
        """.trimIndent()
        val pair = KeysConfigHelper.parseKeyboardGestureTexts(default, custom)
        val q = pair!!.first["q"]!!
        assertEquals("sounds/piano/c4.wav", q.sound)
        // sound-only 覆盖保留原手势和宽度
        assertEquals(GestureAction.SEND_RIME, q.tap!!.action)
        assertEquals("1", q.swipeUp!!.value)
        assertEquals(1.2f, q.width!!, 0.001f)
    }

    @Test
    fun `sound 与外观一起覆盖也保留手势`() {
        val default = """
            keyboard:
              qwerty:
                keys:
                  q: { tap: "q", long_press: { display: "bubble", values: [{ action: commit, value: "q" }] } }
        """.trimIndent()
        val custom = """
            keyboard:
              qwerty:
                keys:
                  q: { sound: "none", background: accent }
        """.trimIndent()
        val q = KeysConfigHelper.parseKeyboardGestureTexts(default, custom)!!.first["q"]!!
        assertEquals("none", q.sound)
        assertEquals(KeyColor.Token("accent"), q.background)
        assertNotNull(q.tap)
        assertNotNull(q.longPress)
    }

    @Test
    fun `sounds 独立于布局段解析内置资产`() {
        // 内置键没有 sound 字段时保持 null（沿用旧兜底）
        val section = KeysConfigHelper.parseKeyboardYamlSection(
            """
            keyboard:
              qwerty:
                keys:
                  q: { tap: "q", sound: sounds/piano/c4.wav }
                  w: { tap: "w" }
            """.trimIndent(),
            "qwerty",
        )!!
        assertEquals("sounds/piano/c4.wav", section["q"]!!.sound)
        assertNull(section["w"]!!.sound)
    }

    @Test
    fun `自定义音效路径限制在 rime 目录内`() {
        val root = Files.createTempDirectory("xime-sound-test").toFile()
        try {
            val rimeDir = File(root, "rime")
            val soundsDir = File(rimeDir, "sounds/piano").apply { mkdirs() }
            val valid = File(soundsDir, "c4.wav").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertEquals(valid.canonicalPath, KeySoundConfig.resolveFile(rimeDir, "sounds/piano/c4.wav")!!.canonicalPath)

            val outside = File(root, "outside.wav").apply { writeBytes(byteArrayOf(1)) }
            assertNull(KeySoundConfig.resolveFile(rimeDir, "../outside.wav"))
            assertNull(KeySoundConfig.resolveFile(rimeDir, outside.absolutePath))
            assertNull(KeySoundConfig.resolveFile(rimeDir, "sounds/piano/missing.wav"))
            assertNull(KeySoundConfig.resolveFile(rimeDir, "sounds/piano/c4.wav", maxBytes = 2))
            assertNull(KeySoundConfig.resolveFile(rimeDir, "none"))
            assertNull(KeySoundConfig.resolveFile(rimeDir, "standard"))
            assertTrue(KeySoundConfig.isBuiltin("delete"))
            assertTrue(KeySoundConfig.isNone("NONE"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `批量解析按唯一文件限制数量与总大小`() {
        val root = Files.createTempDirectory("xime-sound-batch").toFile()
        try {
            val rimeDir = File(root, "rime")
            val dir = File(rimeDir, "sounds/piano").apply { mkdirs() }
            File(dir, "c4.ogg").writeBytes(ByteArray(10) { 1 })
            File(dir, "d4.ogg").writeBytes(ByteArray(10) { 2 })

            val dedup = KeySoundConfig.resolveFiles(
                rimeDir,
                setOf("sounds/piano/c4.ogg", "sounds/piano/c4.ogg"),
            )
            assertEquals(1, dedup.size)

            val limited = KeySoundConfig.resolveFiles(
                rimeDir,
                setOf("sounds/piano/c4.ogg", "sounds/piano/d4.ogg"),
                maxFiles = 1,
            )
            assertEquals(setOf("sounds/piano/c4.ogg"), limited.keys)

            val totalLimited = KeySoundConfig.resolveFiles(
                rimeDir,
                setOf("sounds/piano/c4.ogg", "sounds/piano/d4.ogg"),
                maxTotalBytes = 15,
            )
            assertEquals(setOf("sounds/piano/c4.ogg"), totalLimited.keys)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `未配置 sound 时沿用旧内置分类`() {
        assertEquals("delete", KeySoundConfig.legacyKeyType("delete"))
        assertEquals("delete", KeySoundConfig.legacyKeyType("clear_composition"))
        assertEquals("enter", KeySoundConfig.legacyKeyType("enter"))
        assertEquals("enter", KeySoundConfig.legacyKeyType("newline"))
        assertEquals("space", KeySoundConfig.legacyKeyType("space"))
        assertEquals("standard", KeySoundConfig.legacyKeyType("q"))
    }
}
