package com.maestro.ai.ui.theme

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 毛玻璃容器。
 * - API ≥ 31 :真模糊(`RenderEffect.createBlurEffect`)+ tint + 描边。
 * - API < 31 :仅 tint(略加一档不透明度)+ 描边作为视觉回退。
 *
 * 不强制裁剪父容器,内部已 `clip`。
 */
@Composable
fun Modifier.glassSurface(
    cornerRadius: Dp = 28.dp,
    tintAlpha: Float = 0.08f,
    borderAlpha: Float = 0.12f,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val effectiveTint = if (canBlur) tintAlpha else 0.12f
    val blurMod = if (canBlur) {
        Modifier.graphicsLayer {
            renderEffect = android.graphics.RenderEffect
                .createBlurEffect(20f, 20f, android.graphics.Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }
    } else {
        Modifier
    }
    return this
        .clip(shape)
        .then(blurMod)
        .background(Color.White.copy(alpha = effectiveTint), shape)
        .border(1.dp, Color.White.copy(alpha = borderAlpha), shape)
}

/**
 * 根背景"宇宙发光"。两个径向渐变叠加,bloom 在左上、glow 在右下屏外。
 * `breathing = true` 时透明度按 6s 周期在 0.85 ↔ 1.0 之间走。
 */
@Composable
fun Modifier.bloomBackground(
    bloomColor: Color = Color(0xFF4A3AFF).copy(alpha = 0.35f),
    glowColor: Color  = FluidAccent.copy(alpha = 0.25f),
    breathing: Boolean = true,
): Modifier = composed {
    val alpha by if (breathing) {
        rememberInfiniteTransition(label = "bloomBreath").animateFloat(
            initialValue = 0.85f,
            targetValue  = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(MaestroMotion.BREATH_DURATION_MS),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bloomAlpha",
        )
    } else {
        remember { androidx.compose.runtime.mutableStateOf(1.0f) }
    }
    background(FluidVoid)
        .drawWithBloom(bloomColor, glowColor, alpha)
}

/** 把两个径向渐变画在 Modifier 节点上,避免使用 Canvas Composable。 */
private fun Modifier.drawWithBloom(
    bloomColor: Color,
    glowColor: Color,
    alpha: Float,
): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(bloomColor.copy(alpha = bloomColor.alpha * alpha), Color.Transparent),
            center = Offset(w * 0.20f, 0f),
            radius = w * 0.85f,
        )
    )
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(glowColor.copy(alpha = glowColor.alpha * alpha), Color.Transparent),
            center = Offset(w * 0.80f, h * 1.10f),
            radius = w * 0.75f,
        )
    )
}

/**
 * Spring 反馈点击 — 替代 `clickable` + ripple。按下时 scale 1.0→0.96,松手回弹。
 * 通过 `semantics { role = Button }` + `onClick` 保留 TalkBack/无障碍点击。
 */
@Composable
fun Modifier.springClick(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick(label = null) {
                if (enabled) {
                    currentOnClick()
                    true
                } else {
                    false
                }
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(0.96f, MaestroMotion.springBouncy) }
                    val released = tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, MaestroMotion.springBouncy) }
                    if (released) currentOnClick()
                },
            )
        }
}
