package com.voxleaf.reader.core.ui.components

/** Many imported titles arrive as raw ALL-CAPS filenames; render them in title case without touching stored data. */
fun String.toDisplayTitle(): String {
    if (this != uppercase()) return this
    return lowercase().split(" ").joinToString(" ") { word ->
        word.replaceFirstChar { it.uppercase() }
    }
}
