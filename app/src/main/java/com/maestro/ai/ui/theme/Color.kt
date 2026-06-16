package com.maestro.ai.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ─────────── Surface tier ───────────
val FluidVoid          = Color(0xFF06030F)   // background — 屏幕最底层
val FluidAbyss         = Color(0xFF0E0820)   // surface
val FluidNebula        = Color(0xFF1A1033)   // surfaceVariant
val FluidGlass         = Color.White.copy(alpha = 0.08f)
val FluidGlassBorder   = Color.White.copy(alpha = 0.12f)

// ─────────── Brand & Accent ───────────
val FluidPrimary           = Color(0xFFB388FF)  // 主操作色
val FluidPrimaryContainer  = Color(0xFF3D2B6A)  // 选中胶囊
val FluidAccent            = Color(0xFFFF7EB8)  // 强调点 / Logo 棒头
val FluidCyan              = Color(0xFF00E0FF)  // 渐变冷端
val FluidBloom             = Color(0xFF4A3AFF)  // 根背景 bloom 漫射光

// ─────────── 文本与轮廓 ───────────
val FluidText      = Color(0xFFF2EBFF)
val FluidTextDim   = Color(0xFF9C8FB8)
val FluidOutline   = Color(0xFF3A2E5C)
val FluidError     = Color(0xFFFF6E8A)

// ─────────── 渐变 Brush ───────────
/** 横向 Cyan → Purple → Pink 主光带 */
val FluidPrimaryGradient: Brush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f  to FluidCyan,
        0.55f to FluidPrimary,
        1.0f  to FluidAccent,
    )
)

/**
 * Discover 三张 FeatureCard 用同一条主光带的色相切片。
 * 用 fraction 切:Scene Rec 取冷端、Prompted Rec 居中、AI Radio DJ 暖端。
 */
val FluidGradientCool   = Brush.horizontalGradient(listOf(FluidCyan, FluidPrimary))
val FluidGradientMid    = Brush.horizontalGradient(listOf(FluidPrimary, FluidPrimary.copy(alpha = 0.85f)))
val FluidGradientWarm   = Brush.horizontalGradient(listOf(FluidPrimary, FluidAccent))
