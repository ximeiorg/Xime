package com.kingzcheung.xime.settings

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateBarCommentsConfigTest {

    private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false))

    @Test
    fun `candidate_bar_comments layout 可解析为上下布局`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "candidate_bar_comments:\n  layout: vertical\n"
        )
        assertEquals(CandidateCommentLayout.VERTICAL, config.candidateBarComments?.resolvedLayout())
    }

    @Test
    fun `未配置或非法值默认左右布局`() {
        val config = yaml.decodeFromString(
            XimeConfig.serializer(),
            "style:\n  dark_mode: 2\n"
        )
        assertNull(config.candidateBarComments)
        assertEquals(CandidateCommentLayout.HORIZONTAL, CandidateBarCommentsConfig().resolvedLayout())
        assertEquals(
            CandidateCommentLayout.HORIZONTAL,
            CandidateBarCommentsConfig(layout = "unknown").resolvedLayout(),
        )
        assertEquals(
            CandidateCommentLayout.VERTICAL,
            CandidateBarCommentsConfig(layout = " VERTICAL ").resolvedLayout(),
        )
        assertEquals(
            CandidateCommentLayout.VERTICAL_REVERSE,
            CandidateBarCommentsConfig(layout = "vertical_reverse").resolvedLayout(),
        )
        assertEquals(
            CandidateCommentLayout.VERTICAL_REVERSE,
            CandidateBarCommentsConfig(layout = "reverse").resolvedLayout(),
        )
    }

    @Test
    fun `candidate_bar_comments 合并 custom 覆盖 layout`() {
        val default = CandidateBarCommentsConfig(layout = "horizontal")
        val custom = CandidateBarCommentsConfig(layout = "vertical")
        assertEquals(
            "vertical",
            KeysConfigHelper.mergeCandidateBarCommentsForTest(default, custom)?.layout,
        )
        assertEquals(
            "horizontal",
            KeysConfigHelper.mergeCandidateBarCommentsForTest(default, null)?.layout,
        )
        assertEquals(
            "vertical",
            KeysConfigHelper.mergeCandidateBarCommentsForTest(
                CandidateBarCommentsConfig(layout = "vertical"),
                CandidateBarCommentsConfig(layout = null),
            )?.layout,
        )
    }
}
