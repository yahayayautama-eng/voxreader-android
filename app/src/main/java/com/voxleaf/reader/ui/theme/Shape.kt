package com.voxleaf.reader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Buttons, fields and covers. */
val ControlShape = RoundedCornerShape(4.dp)

/** Cards and panels. */
val CardShape = RoundedCornerShape(8.dp)

val VoxLeafShapes = Shapes(
    extraSmall = ControlShape,
    small = ControlShape,
    medium = CardShape,
    large = CardShape,
    extraLarge = RoundedCornerShape(12.dp),
)
