package com.focustrace

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.theme.FocusTraceTheme
import com.focustrace.ui.theme.SoftBlueHeader
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SoftBluePaletteUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun paletteUsesBlueWhiteAndReadableText() {
        lateinit var palette: ColorScheme
        compose.setContent {
            FocusTraceTheme(ThemeMode.SOFT_BLUE) {
                val colors = MaterialTheme.colorScheme
                SideEffect { palette = colors }
                Text("柔雾蓝")
            }
        }
        fun ratio(a: Color, b: Color): Float {
            val x = a.luminance()
            val y = b.luminance()
            return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
        }
        compose.runOnIdle {
            assertEquals(Color.White, palette.surface)
            assertTrue(palette.primary.blue > palette.primary.red)
            assertTrue(palette.primaryContainer.luminance() > .78f)
            listOf(palette.onPrimary to palette.primary,
                palette.onSurface to palette.surface,
                palette.onSurfaceVariant to palette.surfaceVariant,
                palette.onBackground to SoftBlueHeader,
                palette.primary to SoftBlueHeader,
                palette.onSurfaceVariant to SoftBlueHeader).forEach { (fg, bg) ->
                assertTrue("文字与背景的对比度应至少为 4.5:1", ratio(fg, bg) >= 4.5f)
            }
        }
    }
}
