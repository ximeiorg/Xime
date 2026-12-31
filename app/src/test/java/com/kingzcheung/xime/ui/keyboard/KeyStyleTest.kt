package com.kingzcheung.xime.ui.keyboard

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.settings.KeyBinding
import com.kingzcheung.xime.settings.KeyColor
import com.kingzcheung.xime.viewmodel.ShiftMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class KeyStyleTest {

    private val lightColors = KeyStyleColors(
        accent = Color(0xFF8F73E2),
        special = Color(0xFFE8DEF8),
        key = Color(0xFFFFFFFF),
        keyboard = Color(0xFFFAF8FC),
    )
    private val darkColors = KeyStyleColors(
        accent = Color(0xFFD0BCFF),
        special = Color(0xFF6750A4),
        key = Color(0xFF4A4A4A),
        keyboard = Color(0xFF2B2930),
    )

    @Test
    fun `主题色记号按当前主题解析`() {
        assertEquals(
            lightColors.accent,
            KeyBinding(background = KeyColor.Token("accent")).toKeyStyle(false, lightColors).background,
        )
        assertEquals(
            darkColors.accent,
            KeyBinding(background = KeyColor.Token("primary")).toKeyStyle(true, darkColors).background,
        )
        assertEquals(
            lightColors.special,
            KeyBinding(background = KeyColor.Token("special")).toKeyStyle(false, lightColors).background,
        )
        assertEquals(
            lightColors.key,
            KeyBinding(background = KeyColor.Token("key")).toKeyStyle(false, lightColors).background,
        )
        assertEquals(
            lightColors.keyboard,
            KeyBinding(background = KeyColor.Token("keyboard")).toKeyStyle(false, lightColors).background,
        )
    }

    @Test
    fun `暗色优先取 background_dark`() {
        val binding = KeyBinding(
            background = KeyColor.Token("accent"),
            backgroundDark = KeyColor.Token("special"),
        )
        assertEquals(lightColors.accent, binding.toKeyStyle(false, lightColors).background)
        assertEquals(darkColors.special, binding.toKeyStyle(true, darkColors).background)
    }

    @Test
    fun `固定颜色支持透明度`() {
        val style = KeyBinding(background = KeyColor.Hex(0x80FFFFFF)).toKeyStyle(false, lightColors)
        assertEquals(Color(0x80FFFFFF), style.background)
    }

    @Test
    fun `未知记号与未提供主题色时回退默认`() {
        assertNull(
            KeyBinding(background = KeyColor.Token("bogus")).toKeyStyle(false, lightColors).background
        )
        assertNull(
            KeyBinding(background = KeyColor.Token("accent")).toKeyStyle(false, KeyStyleColors()).background
        )
    }

    @Test
    fun `背景改色后自动选择对比文字色`() {
        val lightBg = KeyBinding(background = KeyColor.Hex(0xFFFFEB3B)).toKeyStyle(false, lightColors)
        val darkBg = KeyBinding(background = KeyColor.Hex(0xFF1F1F1F)).toKeyStyle(false, lightColors)
        assertEquals(Color(0xFF202124), lightBg.textColor)
        assertEquals(Color(0xFFE8EAED), darkBg.textColor)
    }

    @Test
    fun `显式文字色优先于自动对比`() {
        val darkTextOnDarkBg = KeyBinding(
            background = KeyColor.Hex(0xFF1F1F1F),
            textColor = KeyColor.Hex(0xFF202124),
        ).toKeyStyle(false, lightColors)
        val lightTextOnLightBg = KeyBinding(
            background = KeyColor.Hex(0xFFFFEB3B),
            textColor = KeyColor.Hex(0xFFE8EAED),
        ).toKeyStyle(false, lightColors)

        assertEquals(Color(0xFF202124), darkTextOnDarkBg.textColor)
        assertEquals(Color(0xFFE8EAED), lightTextOnLightBg.textColor)
    }

    @Test
    fun `按键文字色支持固定颜色主题记号及透明度`() {
        val fixed = KeyBinding(textColor = KeyColor.Hex(0x80FF8A80)).toKeyStyle(false, lightColors)
        val token = KeyBinding(textColor = KeyColor.Token("accent")).toKeyStyle(false, lightColors)

        assertEquals(Color(0x80FF8A80), fixed.textColor)
        assertNull(fixed.background)
        assertFalse(fixed.isEmpty)
        assertEquals(lightColors.accent, token.textColor)
        assertFalse(token.isEmpty)
    }

    @Test
    fun `按键级背景图优先取暗色并回退亮色`() {
        val lightOnly = KeyBinding(backgroundImage = "themes/a/key_gold.9.png")
        assertEquals("themes/a/key_gold.9.png", lightOnly.toKeyStyle(false, lightColors).backgroundImage)
        assertEquals("themes/a/key_gold.9.png", lightOnly.toKeyStyle(true, darkColors).backgroundImage)
        assertFalse(lightOnly.toKeyStyle(false, lightColors).isEmpty)

        val both = KeyBinding(
            backgroundImage = "themes/a/key_gold.9.png",
            backgroundImageDark = "themes/a/key_gold_dark.9.png",
        )
        assertEquals("themes/a/key_gold.9.png", both.toKeyStyle(false, lightColors).backgroundImage)
        assertEquals("themes/a/key_gold_dark.9.png", both.toKeyStyle(true, darkColors).backgroundImage)
    }

    @Test
    fun `暗色文字色优先且未配置时沿用亮色文字色`() {
        val both = KeyBinding(
            textColor = KeyColor.Hex(0xFF112233),
            textColorDark = KeyColor.Hex(0xFFFFE082),
        )
        assertEquals(Color(0xFF112233), both.toKeyStyle(false, lightColors).textColor)
        assertEquals(Color(0xFFFFE082), both.toKeyStyle(true, darkColors).textColor)

        val lightOnly = KeyBinding(textColor = KeyColor.Hex(0xFF112233))
        assertEquals(Color(0xFF112233), lightOnly.toKeyStyle(false, lightColors).textColor)
        assertEquals(Color(0xFF112233), lightOnly.toKeyStyle(true, darkColors).textColor)
    }

    @Test
    fun `只有暗色文字色时亮色仍按背景自动对比`() {
        val style = KeyBinding(
            background = KeyColor.Hex(0xFFFFEB3B),
            textColorDark = KeyColor.Hex(0xFFAABBCC),
        )
        assertEquals(Color(0xFF202124), style.toKeyStyle(false, lightColors).textColor)
        assertEquals(Color(0xFFAABBCC), style.toKeyStyle(true, darkColors).textColor)
    }

    @Test
    fun `无法解析的文字色回退自动对比且不影响背景`() {
        val style = KeyBinding(
            background = KeyColor.Hex(0xFF1F1F1F),
            textColor = KeyColor.Token("bogus"),
        ).toKeyStyle(false, lightColors)

        assertEquals(Color(0xFF1F1F1F), style.background)
        assertEquals(Color(0xFFE8EAED), style.textColor)
    }

    @Test
    fun `仅配置文字色时同时应用到普通键和特殊键且不改背景`() {
        val env = QwertyRowEnv(
            isAsciiMode = false,
            isShifted = false,
            shiftMode = ShiftMode.OFF,
            keyBackgroundColor = Color.White,
            specialKeyBackgroundColor = Color(0xFF90CAF9),
            keyTextColor = Color.Black,
            specialKeyTextColor = Color.DarkGray,
            shadowEnabled = false,
            shadowElevation = 0.dp,
            shadowShapeRadius = 0.dp,
            onKeyPress = {},
            onKeyPressDown = null,
            onKeyRelease = null,
            onCommitText = null,
            onGestureAction = null,
            onVoiceModeChange = null,
            isSttEnabled = false,
            isVoiceMode = false,
            isVoiceSticky = false,
            schemaName = "",
            enterKeyText = "",
            suppressCursorMove = mutableStateOf(false),
            processSwipeState = { _, _ -> },
            configVersion = 0,
        )
        val style = KeyBinding(textColor = KeyColor.Hex(0xFF0D3B66)).toKeyStyle(false, lightColors)
        val styled = env.withKeyStyle(style)

        assertEquals(Color(0xFF0D3B66), styled.keyTextColor)
        assertEquals(Color(0xFF0D3B66), styled.specialKeyTextColor)
        assertEquals(env.keyBackgroundColor, styled.keyBackgroundColor)
        assertEquals(env.specialKeyBackgroundColor, styled.specialKeyBackgroundColor)
        assertEquals(env.shadowShapeRadius, styled.shadowShapeRadius)
    }
}
