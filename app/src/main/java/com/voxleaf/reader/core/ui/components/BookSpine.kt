package com.voxleaf.reader.core.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.voxleaf.reader.ui.theme.ReaderSerif
import com.voxleaf.reader.ui.theme.SpineColor

/** Key for the shelf -> details cover container transform. Same book, same key, both screens. */
fun bookCoverSharedKey(bookId: String) = "book-cover-$bookId"

/**
 * A book's cover: its own art when it has some, otherwise a flat tile in the book's colour with its
 * initials, the way the Windows library draws it.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun BookSpine(
    title: String,
    bookId: String,
    modifier: Modifier = Modifier,
    coverPath: String? = null,
    cornerRadius: Int = 4,
    sharedScope: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null
) {
    val spine = SpineColor.forKey(bookId)
    val shape = RoundedCornerShape(cornerRadius.dp)
    val coverBitmap = rememberBookCoverBitmap(coverPath)
    val sharedModifier = if (sharedScope != null && animatedScope != null) {
        with(sharedScope) {
            Modifier.sharedBounds(
                rememberSharedContentState(key = bookCoverSharedKey(bookId)),
                animatedVisibilityScope = animatedScope,
                clipInOverlayDuringTransition = OverlayClip(shape)
            )
        }
    } else Modifier

    Box(modifier = modifier.then(sharedModifier).clip(shape).background(spine.fill)) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val fontSize = with(LocalDensity.current) { (maxWidth * 0.38f).toSp() }
                Text(
                    text = bookInitials(title),
                    fontFamily = ReaderSerif,
                    fontSize = fontSize,
                    color = spine.onFill,
                    maxLines = 1,
                    // Decoration: the title is always beside it.
                    modifier = Modifier.clearAndSetSemantics { }
                )
            }
        }
    }
}

private val SMALL_WORDS = setOf("a", "an", "and", "the", "of", "in", "on", "to", "for", "or")

/** Up to two initials, skipping small words unless the title has nothing else. Same rule as on Windows. */
internal fun bookInitials(title: String): String {
    val words = title.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.any(Char::isLetterOrDigit) }
    val telling = words.filterNot { it.lowercase() in SMALL_WORDS }.ifEmpty { words }
    return telling.take(2).joinToString("") { it.first(Char::isLetterOrDigit).uppercase() }.ifEmpty { "?" }
}
