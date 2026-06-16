package com.maestro.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * Glassy Fluid Dark — 全局主题。强制深色,不响应系统主题。
 *
 * 为什么不留浅色:Glassy Fluid 风的辨识全在"深空 + 渐变发光",
 * 浅色版没有同等表现力,做两套是双倍维护成本。见 spec § 2 / § 5.1。
 */
private val MaestroColorScheme = darkColorScheme(
    primary            = FluidPrimary,
    onPrimary          = FluidVoid,
    primaryContainer   = FluidPrimaryContainer,
    onPrimaryContainer = FluidText,

    secondary            = FluidAccent,
    onSecondary          = FluidVoid,
    secondaryContainer   = FluidPrimaryContainer,
    onSecondaryContainer = FluidText,

    tertiary             = FluidCyan,
    onTertiary           = FluidVoid,

    background           = FluidVoid,
    onBackground         = FluidText,
    surface              = FluidAbyss,
    onSurface            = FluidText,
    surfaceVariant       = FluidNebula,
    onSurfaceVariant     = FluidTextDim,

    outline              = FluidOutline,
    error                = FluidError,
    onError              = FluidVoid,
)

@Composable
fun MaestroTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = MaestroColorScheme,
        typography  = MaestroTypography,
        shapes      = MaestroShapeScheme,
        content     = content,
    )
}
