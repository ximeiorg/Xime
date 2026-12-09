package com.kingzcheung.xime.settings

import com.kingzcheung.xime.ui.settings.KeyboardLayoutPreset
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
}
