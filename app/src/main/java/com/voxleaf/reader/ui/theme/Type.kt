package com.voxleaf.reader.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.voxleaf.reader.R

/**
 * The Windows app sets books in Georgia and its interface in Segoe UI. Neither can ship in an Android
 * app, so these are their closest free matches: Gelasio, drawn to Georgia's measurements, and Open Sans.
 */

/** App chrome: navigation, settings, controls, metadata, and dense lists. */
val UiSans = FontFamily(
    Font(R.font.open_sans_regular, FontWeight.Normal),
    Font(R.font.open_sans_medium, FontWeight.Medium),
    Font(R.font.open_sans_semibold, FontWeight.SemiBold),
    Font(R.font.open_sans_bold, FontWeight.Bold),
)

/** Book text, book titles on their own, chapter headings and cover initials. */
val ReaderSerif = FontFamily(
    Font(R.font.gelasio_regular, FontWeight.Normal),
    Font(R.font.gelasio_medium, FontWeight.Medium),
    Font(R.font.gelasio_semibold, FontWeight.SemiBold),
    Font(R.font.gelasio_bold, FontWeight.Bold),
    Font(R.font.gelasio_italic, FontWeight.Normal, FontStyle.Italic),
)

/** The optional monospaced reading font. */
@OptIn(ExperimentalTextApi::class)
val UtilityMono = FontFamily(
    Font(R.font.jetbrains_mono_variable, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.jetbrains_mono_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
)

private val ui = TextStyle(fontFamily = UiSans)

val Typography = Typography(
    displayLarge = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 48.sp, lineHeight = 56.sp),
    displayMedium = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 48.sp),
    displaySmall = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 42.sp),
    headlineLarge = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp),
    // Page titles, 28 semibold in the Windows app.
    headlineMedium = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp),
    headlineSmall = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleLarge = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
    titleSmall = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp),
    bodyLarge = ui.copy(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = ui.copy(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = ui.copy(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = ui.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = ui.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = ui.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)
