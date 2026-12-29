package com.nexcontrol.feature.ssh.terminal

import com.nexcontrol.core.model.TerminalColorSchemeIds
import com.nexcontrol.protocol.terminal.CellStyle

/** ARGB colours for a terminal theme; [ansi] holds the 16 base colours. */
class TerminalColorScheme(
    val id: String,
    val foreground: Int,
    val background: Int,
    val cursor: Int,
    val selection: Int,
    val searchMatch: Int,
    ansi: IntArray,
) {
    /** Full xterm 256-colour palette derived from the 16 base colours. */
    val palette: IntArray = IntArray(PALETTE_SIZE).also { p ->
        ansi.copyInto(p, 0, 0, BASE_COLORS)
        var i = BASE_COLORS
        for (r in 0 until CUBE) for (g in 0 until CUBE) for (b in 0 until CUBE) {
            p[i++] = argb(CUBE_LEVELS[r], CUBE_LEVELS[g], CUBE_LEVELS[b])
        }
        for (gray in 0 until GRAYS) {
            val v = GRAY_START + GRAY_STEP * gray
            p[i++] = argb(v, v, v)
        }
    }

    /** Resolves a packed colour; bold makes the 8 normal colours bright, as most terminals do. */
    fun resolveForeground(color: Int, bold: Boolean): Int = when {
        color == CellStyle.COLOR_DEFAULT -> foreground
        CellStyle.isRgb(color) -> OPAQUE or CellStyle.rgbValue(color)
        else -> {
            val index = CellStyle.paletteIndex(color)
            palette[if (bold && index < NORMAL_COLORS) index + NORMAL_COLORS else index]
        }
    }

    fun resolveBackground(color: Int): Int = when {
        color == CellStyle.COLOR_DEFAULT -> background
        CellStyle.isRgb(color) -> OPAQUE or CellStyle.rgbValue(color)
        else -> palette[CellStyle.paletteIndex(color)]
    }

    companion object {
        private const val PALETTE_SIZE = 256
        private const val BASE_COLORS = 16
        private const val NORMAL_COLORS = 8
        private const val CUBE = 6
        private const val GRAYS = 24
        private const val GRAY_START = 8
        private const val GRAY_STEP = 10
        private const val OPAQUE = 0xFF000000.toInt()
        private val CUBE_LEVELS = intArrayOf(0, 95, 135, 175, 215, 255)

        private fun argb(r: Int, g: Int, b: Int) = OPAQUE or (r shl 16) or (g shl 8) or b
        private fun c(hex: Long) = hex.toInt()

        private val NexDark = TerminalColorScheme(
            TerminalColorSchemeIds.NEX_DARK, c(0xFFD7DEEA), c(0xFF0F1217), c(0xFF6ED8C7), c(0x664D7CFF), c(0x99FFB95C),
            intArrayOf(
                c(0xFF1B2029), c(0xFFF07178), c(0xFF7FD88F), c(0xFFE6C07B), c(0xFF6CA0FF), c(0xFFC792EA), c(0xFF5ED3D3), c(0xFFC1C7D3),
                c(0xFF4B5466), c(0xFFFF8F95), c(0xFFA3F0AD), c(0xFFFFD58C), c(0xFF94BBFF), c(0xFFDDB2F5), c(0xFF8EECEC), c(0xFFF4F6FA),
            ),
        )
        private val NexLight = TerminalColorScheme(
            TerminalColorSchemeIds.NEX_LIGHT, c(0xFF1B2029), c(0xFFF7F8FB), c(0xFF2C5FCC), c(0x552C5FCC), c(0x99FFC45C),
            intArrayOf(
                c(0xFF1B2029), c(0xFFC4302B), c(0xFF2E7D32), c(0xFF9A6700), c(0xFF2C5FCC), c(0xFF8E3FB3), c(0xFF00838F), c(0xFFC1C7D3),
                c(0xFF6B7487), c(0xFFE0453F), c(0xFF43A047), c(0xFFB88200), c(0xFF4A7DE8), c(0xFFA95CCF), c(0xFF0097A7), c(0xFFFFFFFF),
            ),
        )
        private val SolarizedDark = TerminalColorScheme(
            TerminalColorSchemeIds.SOLARIZED_DARK, c(0xFF839496), c(0xFF002B36), c(0xFF93A1A1), c(0x66268BD2), c(0x99B58900),
            intArrayOf(
                c(0xFF073642), c(0xFFDC322F), c(0xFF859900), c(0xFFB58900), c(0xFF268BD2), c(0xFFD33682), c(0xFF2AA198), c(0xFFEEE8D5),
                c(0xFF002B36), c(0xFFCB4B16), c(0xFF586E75), c(0xFF657B83), c(0xFF839496), c(0xFF6C71C4), c(0xFF93A1A1), c(0xFFFDF6E3),
            ),
        )
        private val HighContrast = TerminalColorScheme(
            TerminalColorSchemeIds.HIGH_CONTRAST, c(0xFFFFFFFF), c(0xFF000000), c(0xFFFFFF00), c(0x99FFFFFF), c(0xCCFFFF00),
            intArrayOf(
                c(0xFF000000), c(0xFFFF5555), c(0xFF55FF55), c(0xFFFFFF55), c(0xFF5599FF), c(0xFFFF55FF), c(0xFF55FFFF), c(0xFFFFFFFF),
                c(0xFF808080), c(0xFFFF8080), c(0xFF80FF80), c(0xFFFFFF80), c(0xFF80B3FF), c(0xFFFF80FF), c(0xFF80FFFF), c(0xFFFFFFFF),
            ),
        )
        private val Amber = TerminalColorScheme(
            TerminalColorSchemeIds.AMBER, c(0xFFFFB000), c(0xFF120C00), c(0xFFFFD27F), c(0x66FFB000), c(0x99FFFFFF),
            IntArray(BASE_COLORS) { if (it == 0 || it == 8) c(0xFF2A1C00) else if (it < 8) c(0xFFFFB000) else c(0xFFFFCC55) },
        )

        val all: List<TerminalColorScheme> = listOf(NexDark, NexLight, SolarizedDark, HighContrast, Amber)
        fun byId(id: String): TerminalColorScheme = all.firstOrNull { it.id == id } ?: NexDark
    }
}
