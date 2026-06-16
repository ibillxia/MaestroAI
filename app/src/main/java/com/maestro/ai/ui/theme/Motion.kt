package com.maestro.ai.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** 全局动效 token —— 保证不同组件感官一致。 */
object MaestroMotion {

    /** 按下回弹用,中等阻尼,有适度回弹感。 */
    val springBouncy = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,   // 0.5
        stiffness = Spring.StiffnessMediumLow,            // 400
    )

    /** 透明度 / 颜色平滑切换。 */
    val tweenSmooth = tween<Float>(
        durationMillis = 280,
        easing = FastOutSlowInEasing,
    )

    /** 根背景 bloom 慢呼吸周期(毫秒)。 */
    const val BREATH_DURATION_MS: Int = 6_000
}
