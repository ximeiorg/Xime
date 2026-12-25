package com.kingzcheung.xime.settings

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateBarIconsConfigTest {

    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false))

    @Test
    fun `candidate_bar_icons 配置可以解析`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "candidate_bar_icons:\n" +
                "  logo: \"themes/christmas/logo.png\"\n" +
                "  logo_dark: \"themes/christmas/logo_dark.png\"\n" +
                "  logo_background: true\n" +
                "  toolbar_icon_tint: true\n" +
                "  toolbar_icons:\n" +
                "    emoji: \"themes/christmas/icons/emoji.png\"\n" +
                "    hide_keyboard: \"themes/christmas/icons/hide.png\"\n" +
                "  toolbar_icons_dark:\n" +
                "    emoji: \"themes/christmas/icons/emoji_dark.png\"\n"
        )
        val bar = config.candidateBarIcons
        assertNotNull(bar)
        assertEquals("themes/christmas/logo.png", bar?.logo)
        assertEquals("themes/christmas/logo_dark.png", bar?.logoDark)
        assertEquals(true, bar?.logoBackground)
        assertEquals(true, bar?.toolbarIconTint)
        assertEquals("themes/christmas/icons/emoji.png", bar?.toolbarIcons?.get("emoji"))
        assertEquals("themes/christmas/icons/hide.png", bar?.toolbarIcons?.get("hide_keyboard"))
        assertEquals("themes/christmas/icons/emoji_dark.png", bar?.toolbarIconsDark?.get("emoji"))
    }

    @Test
    fun `未配置 candidate_bar_icons 时为 null`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "style:\n  dark_mode: 2\n"
        )
        assertNull(config.candidateBarIcons)
    }

    @Test
    fun `mergeCandidateBarIcons custom 只覆盖显式字段且图标映射按 id 合并`() {
        val default = CandidateBarIconsConfig(
            logo = "themes/base/logo.png",
            logoDark = "themes/base/logo_dark.png",
            logoBackground = false,
            toolbarIconTint = false,
            toolbarIcons = mapOf(
                "emoji" to "themes/base/emoji.png",
                "clipboard" to "themes/base/clipboard.png",
            ),
        )
        val custom = CandidateBarIconsConfig(
            toolbarIconTint = true,
            toolbarIcons = mapOf("emoji" to "themes/custom/emoji.png"),
            toolbarIconsDark = mapOf("emoji" to "themes/custom/emoji_dark.png"),
        )
        val merged = KeysConfigHelper.mergeCandidateBarIconsForTest(default, custom)
        assertEquals("themes/base/logo.png", merged?.logo)
        assertEquals("themes/base/logo_dark.png", merged?.logoDark)
        assertEquals(false, merged?.logoBackground)
        assertEquals(true, merged?.toolbarIconTint)
        assertEquals("themes/custom/emoji.png", merged?.toolbarIcons?.get("emoji"))
        assertEquals("themes/base/clipboard.png", merged?.toolbarIcons?.get("clipboard"))
        assertEquals("themes/custom/emoji_dark.png", merged?.toolbarIconsDark?.get("emoji"))
    }

    @Test
    fun `dark 缺失时 logo 与工具栏图标回退亮色配置`() {
        val config = CandidateBarIconsConfig(
            logo = "themes/christmas/logo.png",
            logoDark = "  ",
            toolbarIcons = mapOf("emoji" to "themes/christmas/emoji.png"),
            toolbarIconsDark = mapOf("emoji" to ""),
        )
        assertEquals("themes/christmas/logo.png", config.logoFor(isDark = false))
        assertEquals("themes/christmas/logo.png", config.logoFor(isDark = true))
        assertEquals("themes/christmas/emoji.png", config.toolbarIconFor("emoji", isDark = true))
        assertNull(config.toolbarIconFor("clipboard", isDark = true))
    }

    @Test
    fun `dark 配置优先于亮色配置`() {
        val config = CandidateBarIconsConfig(
            logo = "themes/christmas/logo.png",
            logoDark = "themes/christmas/logo_dark.png",
            toolbarIcons = mapOf("emoji" to "themes/christmas/emoji.png"),
            toolbarIconsDark = mapOf("emoji" to "themes/christmas/emoji_dark.png"),
        )
        assertEquals("themes/christmas/logo_dark.png", config.logoFor(isDark = true))
        assertEquals("themes/christmas/emoji_dark.png", config.toolbarIconFor("emoji", isDark = true))
        assertEquals("themes/christmas/emoji.png", config.toolbarIconFor("emoji", isDark = false))
    }
}
