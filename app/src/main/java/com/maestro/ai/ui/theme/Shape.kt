package com.maestro.ai.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Material 3 ShapeScheme — 整体放大一档以贴 Glassy Fluid 风。 */
val MaestroShapeScheme = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small      = RoundedCornerShape(14.dp),
    medium     = RoundedCornerShape(20.dp),
    large      = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** 项目内额外语义 Shape token。 */
object MaestroShapes {
    val thumbnail        = RoundedCornerShape(10.dp)
    val albumLarge       = RoundedCornerShape(28.dp)
    val glassPill        = RoundedCornerShape(28.dp)
    val bottomSheetTop   = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}
