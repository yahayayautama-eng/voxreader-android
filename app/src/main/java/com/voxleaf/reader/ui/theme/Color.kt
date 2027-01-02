package com.voxleaf.reader.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The Windows app's palette (App.xaml), so the two apps read as one product: warm paper, a dark teal
 * accent, hairline borders, and a tint behind the spoken sentence. No gradients, glows or shadows.
 */
val Paper = Color(0xFFFAF9F6)
val PaperSurface = Color(0xFFFFFFFF)
val PaperSubtle = Color(0xFFF2F0EB)
val PaperInk = Color(0xFF20272D)
val PaperInkSecondary = Color(0xFF5B636A)
val PaperHairline = Color(0xFFE3E0D8)
val PaperOutline = Color(0xFF8B8F8C)
val PaperAccent = Color(0xFF216A60)
val PaperAccentInk = Color(0xFFFFFFFF)
val PaperSentenceTint = Color(0xFFF3E7C9)

val Night = Color(0xFF171C20)
val NightSurface = Color(0xFF1F252A)
val NightInk = Color(0xFFE8E4DC)
val NightInkSecondary = Color(0xFFA7ADB2)
val NightHairline = Color(0xFF2E363C)
val NightOutline = Color(0xFF7D868C)
val NightAccent = Color(0xFF5FB3A5)
val NightAccentInk = Color(0xFF171C20)
val NightSentenceTint = Color(0xFF3A3527)

/** Reader-only pages with no counterpart in the Windows app; kept because readers already use them. */
val SepiaPage = Color(0xFFF4EEDF)
val SepiaInk = Color(0xFF382F23)
val SepiaSentenceTint = Color(0xFFE6D3A6)
val BlackPage = Color(0xFF000000)

/** Marker colors for highlighted passages. The order is stored with each highlight, so keep it. */
enum class HighlightColor(val label: String, val fill: Color) {
    Teal("Teal", Color(0xFF5FB3A5)),
    Amber("Amber", Color(0xFFE0B94F)),
    Rose("Rose", Color(0xFFD9798B)),
    Green("Green", Color(0xFF7DB07A)),
    Violet("Violet", Color(0xFFA08BD0));

    companion object {
        fun at(index: Int): HighlightColor = entries.getOrElse(index) { entries.first() }
    }
}

/** Cover colors for books without cover art, the same eight the Windows library uses. */
enum class SpineColor(val fill: Color, val onFill: Color = Color.White) {
    Teal(Color(0xFF216A60)),
    Wine(Color(0xFF7A3E48)),
    Navy(Color(0xFF3F4F7A)),
    Ochre(Color(0xFF8A5A2B)),
    Violet(Color(0xFF5B4B8A)),
    Forest(Color(0xFF2F6B3F)),
    Plum(Color(0xFF7A2F5F)),
    Slate(Color(0xFF4A5560));

    companion object {
        fun forKey(key: String): SpineColor = entries[key.hashCode().mod(entries.size)]
    }
}
