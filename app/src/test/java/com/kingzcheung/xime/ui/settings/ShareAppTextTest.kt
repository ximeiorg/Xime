package com.kingzcheung.xime.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分享文案：版本号与下载页必须被填入占位符（防止模板与参数错位）。 */
class ShareAppTextTest {

    @Test
    fun textContainsVersionAndDownloadUrl() {
        val text = buildShareAppText("3.6.0-alpha.8")

        assertTrue("缺少版本号：$text", text.contains("3.6.0-alpha.8"))
        assertTrue("缺少下载页：$text", text.contains(SHARE_APP_DOWNLOAD_URL))
    }

    @Test
    fun textIsMultiLineEndingWithUrl() {
        val text = buildShareAppText("1.0.0")
        val lines = text.split("\n")

        assertEquals("应是「欢迎语 + 链接」两段", 2, lines.size)
        assertEquals(SHARE_APP_DOWNLOAD_URL, lines[1])
    }
}
