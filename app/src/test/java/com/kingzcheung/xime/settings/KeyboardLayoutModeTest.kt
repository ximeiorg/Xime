package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutModeTest {

    @Test
    fun `解析布局模式取值 非法或空白回退自动`() {
        assertEquals(KeyboardLayoutMode.AUTO, KeyboardLayoutMode.fromValue(null))
        assertEquals(KeyboardLayoutMode.AUTO, KeyboardLayoutMode.fromValue(""))
        assertEquals(KeyboardLayoutMode.AUTO, KeyboardLayoutMode.fromValue("unknown"))
        assertEquals(KeyboardLayoutMode.PHONE, KeyboardLayoutMode.fromValue("phone"))
        assertEquals(KeyboardLayoutMode.TABLET, KeyboardLayoutMode.fromValue(" TABLET "))
    }

    @Test
    fun `自动模式按最小宽度 600dp 划分手机与平板档`() {
        assertFalse(resolveIsTabletLayout(599, KeyboardLayoutMode.AUTO))
        assertTrue(resolveIsTabletLayout(600, KeyboardLayoutMode.AUTO))
        assertFalse(resolveIsTabletLayout(360, KeyboardLayoutMode.AUTO))
        assertTrue(resolveIsTabletLayout(800, KeyboardLayoutMode.AUTO))
    }

    @Test
    fun `手机与平板模式忽略屏幕宽度强制对应档位`() {
        assertFalse(resolveIsTabletLayout(900, KeyboardLayoutMode.PHONE))
        assertTrue(resolveIsTabletLayout(360, KeyboardLayoutMode.TABLET))
    }
}
