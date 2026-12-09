package com.kingzcheung.xime.settings

import com.kingzcheung.xime.ui.settings.KeyboardLayoutPreset
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置布局与 asset 的对应关系：默认布局不写文件，其余各有唯一模板。 */
class LayoutPresetsTest {

    @Test
    fun defaultLayoutWritesNothing() {
        assertNull(LayoutPresets.assetPath(KeyboardLayoutPreset.Default))
    }

    @Test
    fun otherLayoutsHaveDistinctTemplates() {
        val paths = KeyboardLayoutPreset.entries
            .filter { it != KeyboardLayoutPreset.Default }
            .map { LayoutPresets.assetPath(it) }

        assertEquals(3, paths.size)
        assertTrue("模板路径不能重复：$paths", paths.toSet().size == paths.size)
        paths.forEach { path ->
            assertTrue("模板应位于 assets/layout_presets/ 下：$path", path!!.startsWith("layout_presets/"))
        }
    }

    @Test
    fun targetFileLivesInRimeDir() {
        val file = LayoutPresets.FILE_NAME
        assertEquals("xime.custom.yaml", file)
    }

    /**
     * 向导应用布局后要把 `style.color_scheme` 写进主题偏好，否则键盘仍用旧配色。
     * 这里锁住前提：除默认布局外，每个模板都声明一套自己的配色，且亮/暗指向
     * 同一个 id（偏好项只有一个主题 id），该 id 在 color_schemes 中有定义。
     */
    @Test
    fun nonDefaultPresetsDeclareTheirOwnColorScheme() {
        KeyboardLayoutPreset.entries
            .filter { it.presetAsset != null }
            .forEach { preset ->
                val yaml = repoFile("src/main/assets/${preset.presetAsset}").readText()
                val (light, dark) = styleColorScheme(yaml)
                assertEquals("${preset.id} 的亮/暗主题应指向同一个配色", light, dark)
                assertTrue(
                    "${preset.id} 的主题 $light 未在 color_schemes 中定义",
                    light in definedColorSchemes(yaml),
                )
            }
    }

    /** 取 `style.color_scheme` 下的 light/dark。 */
    private fun styleColorScheme(yaml: String): Pair<String, String> {
        val lines = yaml.lines()
        val start = lines.indexOfFirst { it == "  color_scheme:" }
        assertTrue("缺少 style.color_scheme", start >= 0)
        var light: String? = null
        var dark: String? = null
        for (line in lines.drop(start + 1)) {
            if (line.isBlank()) continue
            if (!line.startsWith("    ")) break
            val key = line.trim().substringBefore(':').trim()
            val value = line.trim().substringAfter(':').substringBefore('#').trim()
            when (key) {
                "light" -> light = value
                "dark" -> dark = value
            }
        }
        return requireNotNull(light) to requireNotNull(dark)
    }

    /** 取顶层 `color_schemes` 下的配色 id（两空格缩进、无更深缩进的行）。 */
    private fun definedColorSchemes(yaml: String): Set<String> {
        val lines = yaml.lines()
        val start = lines.indexOfFirst { it == "color_schemes:" }
        assertTrue("缺少 color_schemes", start >= 0)
        return lines.drop(start + 1)
            .takeWhile { line -> line.isBlank() || line.startsWith("  ") }
            .filter { it.startsWith("  ") && !it.startsWith("    ") }
            .map { it.trim().removeSuffix(":") }
            .toSet()
    }

    /** 定位仓库内文件（单测 workingDir 可能是模块目录或仓库根目录，逐级向上查找）。 */
    private fun repoFile(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            File(dir, rel).takeIf { it.exists() }?.let { return it }
            File(dir, "app/$rel").takeIf { it.exists() }?.let { return it }
            dir = dir.parentFile
        }
        error("file not found: $rel")
    }
}
