package com.kingzcheung.xime.settings

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateBarBadgeConfigTest {

    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false))

    @Test
    fun `candidate_bar_badge 配置可以解析`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "candidate_bar_badge:\n  show_index: true\n"
        )
        assertEquals(true, config.candidateBarBadge?.showIndex)
    }

    @Test
    fun `默认不配置 candidate_bar_badge 时不显示`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "style:\n  dark_mode: 2\n"
        )
        assertNull(config.candidateBarBadge)
    }

    @Test
    fun `candidate_bar_badge 合并不覆盖为 null 且 custom 可关闭`() {
        val default = CandidateBarBadgeConfig(showIndex = false)
        val custom = CandidateBarBadgeConfig(showIndex = true)
        assertEquals(true, KeysConfigHelper.mergeCandidateBarBadgeForTest(default, custom)?.showIndex)
        assertEquals(false, KeysConfigHelper.mergeCandidateBarBadgeForTest(default, null)?.showIndex)
        assertNull(KeysConfigHelper.mergeCandidateBarBadgeForTest(null, null))
        assertEquals(
            false,
            KeysConfigHelper.mergeCandidateBarBadgeForTest(
                CandidateBarBadgeConfig(showIndex = true),
                CandidateBarBadgeConfig(showIndex = false),
            )?.showIndex,
        )
    }
}
