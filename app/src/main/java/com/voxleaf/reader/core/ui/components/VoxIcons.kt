package com.voxleaf.reader.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxleaf.reader.ui.theme.UiSans

/** One line-drawn icon set for the whole app: 24-unit grid, 1.6 stroke, round ends. */
object VoxIcons {
    val Book = icon("Book", "M7 3H17A2 2 0 0 1 19 5V19A2 2 0 0 1 17 21H7A2 2 0 0 1 5 19V5A2 2 0 0 1 7 3Z", "M8 7H16", "M5 18H19")
    val Library = icon("Library", "M4 4H8V20H4Z", "M8 4H12V20H8Z", "M13.5 5L17.1 4L21.1 19L17.5 20Z")
    val Bookmark = icon("Bookmark", "M6 3H18V21L12 17L6 21Z")
    val Voice = icon("Voice", "M4 9V15H8L13 19V5L8 9Z", "M16 9A4 4 0 0 1 16 15", "M18.5 6.5A8 8 0 0 1 18.5 17.5")
    val Settings = icon(
        "Settings", "M9 12A3 3 0 1 0 15 12A3 3 0 1 0 9 12", "M12 3V6", "M12 18V21", "M3 12H6", "M18 12H21",
        "M5.6 5.6L7.8 7.8", "M16.2 16.2L18.4 18.4", "M18.4 5.6L16.2 7.8", "M7.8 16.2L5.6 18.4"
    )
    val Back = icon("Back", "M20 12H4", "M10 6L4 12L10 18")
    val TextSize = icon("TextSize", "M3 17L8 5L13 17", "M5 13H11", "M13.5 20L17.5 11L21.5 20", "M15 17H20")
    val Theme = icon(
        "Theme", "M8 12A4 4 0 1 0 16 12A4 4 0 1 0 8 12", "M12 3V5", "M12 19V21", "M3 12H5", "M19 12H21",
        "M5.6 5.6L7 7", "M17 17L18.4 18.4", "M18.4 5.6L17 7", "M7 17L5.6 18.4",
        filled = "M12 8A4 4 0 0 1 12 16Z"
    )
    val Search = icon("Search", "M4.5 10.5A6 6 0 1 0 16.5 10.5A6 6 0 1 0 4.5 10.5", "M15 15L20.5 20.5")
    val Play = icon("Play", "M8 5L19 12L8 19Z", filled = "M8 5L19 12L8 19Z")
    val Pause = icon("Pause", "M9 5V19", "M15 5V19", stroke = 2.6f)
    val PreviousChapter = icon("PreviousChapter", "M6 5V19", "M19 5V19L9 12Z")
    val NextChapter = icon("NextChapter", "M18 5V19", "M5 5V19L15 12Z")
    val Previous = icon("Previous", "M14 6L8 12L14 18")
    val Next = icon("Next", "M10 6L16 12L10 18")
    val Down = icon("Down", "M7 10L12 15L17 10")
    val More = icon("More", "M5 12H5.01", "M12 12H12.01", "M19 12H19.01", stroke = 3f)
    val Grid = icon("Grid", "M4 4H10V10H4Z", "M14 4H20V10H14Z", "M4 14H10V20H4Z", "M14 14H20V20H14Z")
    val List = icon("List", "M8 6H20", "M8 12H20", "M8 18H20", "M4 6H4.01", "M4 12H4.01", "M4 18H4.01")
    val Moon = icon("Moon", "M19 14A8 8 0 0 1 10 4A8 8 0 1 0 19 14Z")
    internal val RewindArc = icon("Rewind", "M4.5 12A7.5 7.5 0 1 0 6.7 6.7", "M4.5 3.4V7.2H8.3")
    internal val ForwardArc = icon("Forward", "M19.5 12A7.5 7.5 0 1 1 17.3 6.7", "M19.5 3.4V7.2H15.7")

    private fun icon(name: String, vararg paths: String, filled: String? = null, stroke: Float = 1.6f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            filled?.let { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = stroke,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round
                )
            }
        }.build()
}

/** The circular arrow with the number of seconds inside it. */
@Composable
fun SkipSecondsIcon(
    forward: Boolean,
    seconds: Int,
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    tint: Color = LocalContentColor.current
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).semantics { contentDescription = description }
    ) {
        Icon(
            if (forward) VoxIcons.ForwardArc else VoxIcons.RewindArc,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size)
        )
        // Sized from the icon, not the reader's text setting: larger text would spill out of the ring.
        val fontSize = with(LocalDensity.current) { (size * 0.31f).toSp() }
        Text(
            text = seconds.toString(),
            style = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Bold, fontSize = fontSize),
            color = tint,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { }
        )
    }
}
