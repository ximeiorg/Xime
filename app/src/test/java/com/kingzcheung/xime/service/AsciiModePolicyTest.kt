package com.kingzcheung.xime.service

import android.content.Context
import android.content.SharedPreferences
import com.kingzcheung.xime.settings.SettingsPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * 中/西文模式持久化决策（[AsciiModePolicy]）与偏好存储语义测试：
 * - 关闭开关时与原会话级行为完全一致（默认中文、密码框临时英文、纯英文方案保持英文）
 * - 开启开关时跨会话保持用户显式切换状态，同时隔离密码框、数字面板同步与纯英文方案
 * - 关闭开关时清空历史记忆，防止日后重新开启复活旧英文态
 */
class AsciiModePolicyTest {

    // ── baselineAscii / resolveStartAscii ─────────────────

    @Test
    fun `关闭记忆开关时普通方案始终回落中文`() {
        assertFalse(
            AsciiModePolicy.baselineAscii(
                schemaDefaultsToAscii = false,
                rememberEnabled = false,
                persistedAscii = true,
            )
        )
        assertFalse(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                rememberEnabled = false,
                persistedAscii = true,
            )
        )
    }

    @Test
    fun `开启记忆开关时普通方案恢复持久化中英文状态`() {
        assertTrue(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = true,
            )
        )
        assertTrue(
            AsciiModePolicy.baselineAscii(
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = true,
            )
        )
        assertFalse(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
        assertFalse(
            AsciiModePolicy.baselineAscii(
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
    }

    @Test
    fun `密码框临时强制英文但基准归位态仍遵循用户记忆`() {
        assertTrue(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = true,
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
        // 离开密码框归位：仍回中文
        assertFalse(
            AsciiModePolicy.baselineAscii(
                schemaDefaultsToAscii = false,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
    }

    @Test
    fun `纯英文方案无论记忆开关与记忆值始终保持英文`() {
        assertTrue(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = false,
                schemaDefaultsToAscii = true,
                rememberEnabled = false,
                persistedAscii = false,
            )
        )
        assertTrue(
            AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = false,
                schemaDefaultsToAscii = true,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
        assertTrue(
            AsciiModePolicy.baselineAscii(
                schemaDefaultsToAscii = true,
                rememberEnabled = true,
                persistedAscii = false,
            )
        )
    }

    // ── shouldPersistToggle ───────────────────────────────

    @Test
    fun `仅开启开关且用户显式在普通主键盘切换时落盘`() {
        assertTrue(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.USER_TOGGLE,
                rememberEnabled = true,
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                inNumberPanel = false,
            )
        )
    }

    @Test
    fun `关闭开关或面板同步或密码框或纯英文方案均不写入持久化记忆`() {
        assertFalse(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.USER_TOGGLE,
                rememberEnabled = false,
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                inNumberPanel = false,
            )
        )
        assertFalse(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.PANEL_SYNC,
                rememberEnabled = true,
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                inNumberPanel = false,
            )
        )
        assertFalse(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.USER_TOGGLE,
                rememberEnabled = true,
                isPasswordEditor = true,
                schemaDefaultsToAscii = false,
                inNumberPanel = false,
            )
        )
        assertFalse(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.USER_TOGGLE,
                rememberEnabled = true,
                isPasswordEditor = false,
                schemaDefaultsToAscii = true,
                inNumberPanel = false,
            )
        )
        assertFalse(
            AsciiModePolicy.shouldPersistToggle(
                reason = AsciiModeController.Reason.USER_TOGGLE,
                rememberEnabled = true,
                isPasswordEditor = false,
                schemaDefaultsToAscii = false,
                inNumberPanel = true,
            )
        )
    }

    // ── SettingsPreferences 读写与关闭清理 ────────────────

    @Test
    fun `偏好默认关闭且关闭开关时清除历史英文记忆`() {
        val context = mockPrefsContext()

        assertFalse(SettingsPreferences.isRememberAsciiModeEnabled(context))
        assertFalse(SettingsPreferences.getPersistedAsciiMode(context))

        SettingsPreferences.setRememberAsciiModeEnabled(context, true)
        SettingsPreferences.setPersistedAsciiMode(context, true)
        assertTrue(SettingsPreferences.isRememberAsciiModeEnabled(context))
        assertTrue(SettingsPreferences.getPersistedAsciiMode(context))

        // 关闭开关：同时清理历史记忆
        SettingsPreferences.setRememberAsciiModeEnabled(context, false)
        assertFalse(SettingsPreferences.isRememberAsciiModeEnabled(context))
        assertFalse(SettingsPreferences.getPersistedAsciiMode(context))

        // 再次打开开关不会复活旧英文态
        SettingsPreferences.setRememberAsciiModeEnabled(context, true)
        assertFalse(SettingsPreferences.getPersistedAsciiMode(context))
    }

    private fun mockPrefsContext(): Context {
        val store = mutableMapOf<String, Any>()
        val editor = mock<SharedPreferences.Editor>()
        whenever(editor.putBoolean(any(), any())).doAnswer { inv ->
            store[inv.getArgument(0)] = inv.getArgument<Boolean>(1)
            editor
        }
        whenever(editor.apply()).then { }

        val prefs = mock<SharedPreferences>()
        whenever(prefs.getBoolean(any(), any())).doAnswer { inv ->
            val key = inv.getArgument<String>(0)
            val def = inv.getArgument<Boolean>(1)
            (store[key] as? Boolean) ?: def
        }
        whenever(prefs.edit()).thenReturn(editor)

        val context = mock<Context>()
        whenever(context.getSharedPreferences(any(), any())).thenReturn(prefs)
        return context
    }
}
