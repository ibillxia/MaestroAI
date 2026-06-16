# Glassy Fluid 主题翻新 + Logo 重做 — 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把 MaestroAI 的全局 Theme 翻新成 Google Fluid (Glassy 变体) 风,并把启动器 Logo 替换成"渐变流光 M + 指挥棒发光点"。所有 Compose 页面通过 token 自动继承新风,不重写任何业务逻辑或页面布局。

**Architecture:** 把视觉语言收敛到 `ui/theme/` 下 6 个文件(Color/Shape/Type/Motion/Modifiers/Theme),Compose 屏幕只做"硬编码 → token"的微调。新增 3 个 reusable Modifier(`glassSurface`/`bloomBackground`/`springClick`)在 `MainScreen` 根背景层和卡片层启用毛玻璃 + 发光氛围 + spring 反馈。Logo 重写为两个 vector drawable,沿用现有 adaptive icon 入口。

**Tech Stack:** Kotlin 2.3.0 · Compose BOM 2025.04.00 · Material 3 · minSdk 26 / compileSdk 35。无新依赖。

**Spec:** `docs/superpowers/specs/2026-06-16-glassy-fluid-redesign-design.md`

**注意 — 现有项目状态:**
- `CLAUDE.md` 明确 "No automated tests exist yet",本计划同样不引入 Compose UI 测试,**每个 task 的验证 = `./gradlew assembleDebug` 编译通过 + 必要时人工目视**。
- `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/` 已经是空目录,spec § 9.4 "PNG 后备清理" 不需要执行。
- `ui/profile/ShareCardSheet.kt` 中 `keywordGradient(...)` 是**产品功能**(根据周报关键词换分享卡背景色),不属于主题层,**整个文件本计划不动**。
- `ui/profile/SettingsScreen.kt` 中四处 `Color(0xFFC62828)`(警告红)用于"未授予外部存储权限"提示色,本计划保留(spec 中的 `FluidError = #FF6E8A` 是更温和的玫瑰红,但用于权限警告时辨识度不够,迁移会牺牲可用性)。

---

## File Structure

### 新增

| 文件 | 责任 |
|---|---|
| `app/src/main/java/com/maestro/ai/ui/theme/Color.kt` | Glassy Fluid 色板常量 + 三个 Brush(`FluidPrimaryGradient`/`FluidBloom`/`FluidPinkGlow`) |
| `app/src/main/java/com/maestro/ai/ui/theme/Shape.kt` | `MaterialShapes`(给 Material 3 ShapeScheme)+ `MaestroShapes` 语义对象 |
| `app/src/main/java/com/maestro/ai/ui/theme/Type.kt` | `MaestroTypography`(字号/字重/letterSpacing) |
| `app/src/main/java/com/maestro/ai/ui/theme/Motion.kt` | `MaestroMotion`(spring/tween/breath token) |
| `app/src/main/java/com/maestro/ai/ui/theme/Modifiers.kt` | `glassSurface()` / `bloomBackground()` / `springClick()` |

### 重写(替换文件全部内容)

| 文件 | 变化 |
|---|---|
| `app/src/main/java/com/maestro/ai/ui/theme/Theme.kt` | 强制 dark,装配新 token,删除浅色 ColorScheme |
| `app/src/main/res/drawable/ic_launcher_background.xml` | 径向渐变深紫底 |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | M 笔画 + 棒头光点 + 光晕 |

### 微调(token 替换,不动业务逻辑)

| 文件 | Task |
|---|---|
| `app/src/main/java/com/maestro/ai/ui/MainScreen.kt` | Task 8 |
| `app/src/main/java/com/maestro/ai/ui/discover/DiscoverScreen.kt` | Task 9 |
| `app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt` | Task 10 |
| `app/src/main/java/com/maestro/ai/ui/player/PlayerScreen.kt` | Task 11 |
| `app/src/main/java/com/maestro/ai/ui/player/MiniPlayerBar.kt` | Task 11 |
| `app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt` | Task 12 |
| `app/src/main/java/com/maestro/ai/ui/discover/SceneRecScreen.kt` | Task 13 |
| `app/src/main/java/com/maestro/ai/ui/discover/PromptedRecScreen.kt` | Task 13 |
| `app/src/main/java/com/maestro/ai/ui/discover/DjModeScreen.kt` | Task 13 |
| `app/src/main/java/com/maestro/ai/ui/profile/SettingsScreen.kt` | Task 14 |
| `app/src/main/java/com/maestro/ai/ui/profile/LocalMusicScreen.kt` | Task 14 |
| `app/src/main/java/com/maestro/ai/ui/profile/RecentPlaysScreen.kt` | Task 14 |
| `app/src/main/java/com/maestro/ai/ui/profile/WeeklyReportScreen.kt` | Task 14 |
| `app/src/main/java/com/maestro/ai/ui/profile/components/PortraitDashboard.kt` | Task 14 |
| `app/src/main/java/com/maestro/ai/ui/profile/components/WeeklyReportCard.kt` | Task 14 |

### 不动

`ai/`、`data/`、`player/MusicPlayerManager.kt`、`Strings.kt`、`AndroidManifest.xml`、`build.gradle.kts`、`gradle/libs.versions.toml`、`MaestroApp.kt`、`ui/MainActivity.kt`、`ui/profile/ShareCardSheet.kt`。

---

## Task 1: 色板 — `Color.kt`

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/theme/Color.kt`

- [ ] **Step 1: 创建文件**

```kotlin
package com.maestro.ai.ui.theme

import androidx.compose.ui.geometry.Offset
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
```

- [ ] **Step 2: 编译**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL(只是新增文件,旧代码尚未引用)

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Color.kt
git commit -m "feat(theme): add Glassy Fluid color palette and gradient brushes"
```

---

## Task 2: 形状 — `Shape.kt`

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/theme/Shape.kt`

- [ ] **Step 1: 创建文件**

```kotlin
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
```

- [ ] **Step 2: 编译**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Shape.kt
git commit -m "feat(theme): add ShapeScheme and MaestroShapes semantic tokens"
```

---

## Task 3: 字体 — `Type.kt`

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/theme/Type.kt`

- [ ] **Step 1: 创建文件**

```kotlin
package com.maestro.ai.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val SystemFamily = FontFamily.Default

/** Maestro Typography:沿用系统默认字族,覆盖字号/字重/letterSpacing。 */
val MaestroTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = SystemFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.5.sp,
    ),
)
```

- [ ] **Step 2: 编译**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Type.kt
git commit -m "feat(theme): add MaestroTypography (bold headline, refined sizes)"
```

---

## Task 4: 动效 token — `Motion.kt`

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/theme/Motion.kt`

- [ ] **Step 1: 创建文件**

```kotlin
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
```

- [ ] **Step 2: 编译**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Motion.kt
git commit -m "feat(theme): add MaestroMotion spring/tween/breath tokens"
```

---

## Task 5: Modifier 工具 — `Modifiers.kt`

**Files:**
- Create: `app/src/main/java/com/maestro/ai/ui/theme/Modifiers.kt`

> 三个 Modifier 都依赖前 4 个 task 的 token。

- [ ] **Step 1: 创建文件**

```kotlin
package com.maestro.ai.ui.theme

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
): Modifier = androidx.compose.ui.draw.drawBehind {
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
 */
@Composable
fun Modifier.springClick(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val scale = remember { Animatable(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(0.96f, MaestroMotion.springBouncy) }
                    val released = tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, MaestroMotion.springBouncy) }
                    if (released) onClick()
                },
            )
        }
}
```

- [ ] **Step 2: 编译**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL

> 如果出现 `Animatable` / `infiniteRepeatable` import 报错,确认 `androidx.compose.animation:animation-core` 已经被 `compose-bom` 拉入(我们用的 BOM 2025.04.00 默认包含)。

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Modifiers.kt
git commit -m "feat(theme): add glassSurface/bloomBackground/springClick modifiers"
```

---

## Task 6: 重写 `Theme.kt`

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/theme/Theme.kt`(整个文件替换)

- [ ] **Step 1: 替换文件全部内容**

```kotlin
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
```

- [ ] **Step 2: 编译 + lint**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL — 此时 app 已经在新 ColorScheme/Shapes/Typography 下跑,但旧硬编码颜色还没替换,所以视觉上仅 onSurface/onBackground 等文本颜色明显变化,大部分页面看起来仍接近原貌。

- [ ] **Step 3: 视觉烟测(可选)**

如果方便,`./gradlew installDebug` 装到设备,启动 app 看一眼:不应崩溃;Recommend 大标题已经是 Bold + 微负字距;深色色调略偏冷紫(从 `#0D0D0D` 变成 `#06030F`)。

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/theme/Theme.kt
git commit -m "feat(theme): rewrite MaestroTheme to force dark Glassy Fluid"
```

---

## Task 7: Logo Drawables

**Files:**
- Modify: `app/src/main/res/drawable/ic_launcher_background.xml`
- Modify: `app/src/main/res/drawable/ic_launcher_foreground.xml`

> 安装到设备后,新图标在桌面/抽屉立即生效。

- [ ] **Step 1: 替换 background**

`app/src/main/res/drawable/ic_launcher_background.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="radial"
                android:centerX="32"
                android:centerY="32"
                android:gradientRadius="86">
                <item android:offset="0.0" android:color="#FF2A1A4D"/>
                <item android:offset="1.0" android:color="#FF0A0420"/>
            </gradient>
        </aapt:attr>
    </path>
</vector>
```

- [ ] **Step 2: 替换 foreground**

`app/src/main/res/drawable/ic_launcher_foreground.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <!-- M 笔画(渐变描边) -->
    <path
        android:pathData="M36.72,71.28 Q45.36,32.4 54,58.32 Q62.64,32.4 71.28,71.28"
        android:strokeWidth="6"
        android:strokeLineCap="round"
        android:fillColor="@android:color/transparent">
        <aapt:attr name="android:strokeColor">
            <gradient
                android:type="linear"
                android:startX="36" android:startY="54"
                android:endX="72"   android:endY="54">
                <item android:offset="0.0"  android:color="#FF00E0FF"/>
                <item android:offset="0.55" android:color="#FFB388FF"/>
                <item android:offset="1.0"  android:color="#FFFF7EB8"/>
            </gradient>
        </aapt:attr>
    </path>

    <!-- 棒头光点(右脚,实心白) -->
    <path
        android:pathData="M71.28,71.28 m -5,0 a 5,5 0 1,0 10,0 a 5,5 0 1,0 -10,0"
        android:fillColor="#FFFFFFFF"/>

    <!-- 棒头外圈光晕(粉色描边) -->
    <path
        android:pathData="M71.28,71.28 m -8,0 a 8,8 0 1,0 16,0 a 8,8 0 1,0 -16,0"
        android:strokeWidth="1.4"
        android:strokeColor="#B3FF7EB8"
        android:fillColor="@android:color/transparent"/>
</vector>
```

- [ ] **Step 3: 编译 + 安装看效果**

Run: `./gradlew installDebug`
Expected: BUILD SUCCESSFUL,装到设备后桌面/抽屉的 Maestro 图标变成深紫底 + 渐变 M + 白色光点。圆形启动器、方形、squircle 都不应裁掉 M 主体。

> 如果发现 M 笔画在某些第三方启动器被边裁,允许把第二个 path 的 strokeWidth 从 6 微调至 5(M 不会因此变化太多,光晕外圈仍 8px 半径)。

- [ ] **Step 4: Commit**

```bash
git add app/src/main/res/drawable/ic_launcher_background.xml \
        app/src/main/res/drawable/ic_launcher_foreground.xml
git commit -m "feat(brand): replace launcher logo with Glassy Fluid baton-trail M"
```

---

## Task 8: `MainScreen` —— 根 bloom + 导航毛玻璃

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/MainScreen.kt`

> 现状:`Scaffold` 默认背景,`NavigationBar` 用 `containerColor = MaterialTheme.colorScheme.surface`。
> 目标:Scaffold 加根 `bloomBackground`(Profile 路由族静止);导航栏改 transparent + glassSurface。

- [ ] **Step 1: 在文件 import 区追加**

修改 `app/src/main/java/com/maestro/ai/ui/MainScreen.kt`,在已有 import 末尾追加:

```kotlin
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import com.maestro.ai.ui.theme.bloomBackground
import com.maestro.ai.ui.theme.glassSurface
```

- [ ] **Step 2: 在 `Scaffold` 上叠 bloom 背景**

定位现有代码(约第 75 行):

```kotlin
    Scaffold(
        bottomBar = {
            ...
        }
    ) { innerPadding ->
        NavHost(
```

替换为:

```kotlin
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .bloomBackground(
                breathing = currentRoute?.startsWith("profile") != true
            ),
        containerColor = Color.Transparent,
        bottomBar = {
            ...
        }
    ) { innerPadding ->
        NavHost(
```

- [ ] **Step 3: NavigationBar 改毛玻璃**

定位(约第 82 行):

```kotlin
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
```

替换为:

```kotlin
                    NavigationBar(
                        modifier = Modifier.glassSurface(cornerRadius = 0.dp),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp
                    ) {
```

- [ ] **Step 4: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: 视觉烟测**

`./gradlew installDebug`,切到 Recommend / Discover 看到深紫宇宙背景慢呼吸;切到 Profile 呼吸停止;底部导航栏在内容上方有毛玻璃质感(API 31+)或半透明描边(API 26-30)。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/MainScreen.kt
git commit -m "feat(ui): apply bloom background and glass navigation bar"
```

---

## Task 9: `DiscoverScreen` —— 三卡渐变统一 + spring click

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/discover/DiscoverScreen.kt`

> 现状:三张 FeatureCard 各自用 `gradient = listOf(Color(0xFF6366F1), Color(0xFF8B5CF6))`(45 行起)等三套独立颜色,且 `Modifier.clickable {}` + `RoundedCornerShape(20.dp)`。
> 目标:统一到 `FluidGradientCool/Mid/Warm`,圆角 → `MaterialTheme.shapes.large`,点击 → `springClick`。

- [ ] **Step 1: 修改 import 区**

去掉:

```kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
```

加上:

```kotlin
import androidx.compose.ui.graphics.Brush
import com.maestro.ai.ui.theme.FluidGradientCool
import com.maestro.ai.ui.theme.FluidGradientMid
import com.maestro.ai.ui.theme.FluidGradientWarm
import com.maestro.ai.ui.theme.springClick
```

> `Brush` 仍要用(`FeatureCard` 形参 `gradient: List<Color>` 即将改 `brush: Brush`),`Color` 仅在 White / White.copy 时仍需要 —— 但 White 来自 `androidx.compose.ui.graphics.Color`,所以**保留** `Color` 的 import。最终 import 段:删除 `clickable`、`RoundedCornerShape`,保留 `Brush` 和 `Color`,新增四个 theme import。

- [ ] **Step 2: 替换三张 FeatureCard 的渐变**

定位三处 `FeatureCard(... gradient = listOf(Color(0xFF...), Color(0xFF...)) ...)`(约第 45/56/67 行)。

把:

```kotlin
            FeatureCard(
                icon = Icons.Filled.CameraAlt,
                title = S.sceneRec,
                description = S.sceneRecDesc,
                gradient = listOf(Color(0xFF6366F1), Color(0xFF8B5CF6)),
                onClick = onNavigateScene
            )
        }

        // Prompted Rec card
        item {
            FeatureCard(
                icon = Icons.Filled.Chat,
                title = S.promptedRec,
                description = S.promptedRecDesc,
                gradient = listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)),
                onClick = onNavigateChat
            )
        }

        // AI Radio DJ card
        item {
            FeatureCard(
                icon = Icons.Filled.Radio,
                title = S.aiRadioDj,
                description = S.aiRadioDjDesc,
                gradient = listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
                onClick = onNavigateDj
            )
        }
```

替换成:

```kotlin
            FeatureCard(
                icon = Icons.Filled.CameraAlt,
                title = S.sceneRec,
                description = S.sceneRecDesc,
                brush = FluidGradientCool,
                onClick = onNavigateScene
            )
        }

        // Prompted Rec card
        item {
            FeatureCard(
                icon = Icons.Filled.Chat,
                title = S.promptedRec,
                description = S.promptedRecDesc,
                brush = FluidGradientMid,
                onClick = onNavigateChat
            )
        }

        // AI Radio DJ card
        item {
            FeatureCard(
                icon = Icons.Filled.Radio,
                title = S.aiRadioDj,
                description = S.aiRadioDjDesc,
                brush = FluidGradientWarm,
                onClick = onNavigateDj
            )
        }
```

- [ ] **Step 3: 改 `FeatureCard` 形参 + 圆角 + 点击**

把 `private fun FeatureCard(...)` 整个函数替换为:

```kotlin
@Composable
private fun FeatureCard(
    icon: ImageVector,
    title: String,
    description: String,
    brush: Brush,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .springClick(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(brush)
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        description,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }

                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Filled.ChevronRight, null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
```

- [ ] **Step 4: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/discover/DiscoverScreen.kt
git commit -m "feat(ui/discover): unify feature cards to Fluid gradient slices + spring click"
```

---

## Task 10: `RecommendScreen` —— PlaylistCard / SongRow

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt`

> 现状:`PlaylistCard` 有两处 `RoundedCornerShape(12.dp)` + `clickable {}`,`SongRow` 有两处 `RoundedCornerShape(6.dp)` + `clickable {}`,顶部"For You 提示" Card 有 `RoundedCornerShape(12.dp)`。

- [ ] **Step 1: 修改 import 区**

去掉:

```kotlin
import androidx.compose.foundation.clickable
```

加上:

```kotlin
import com.maestro.ai.ui.theme.MaestroShapes
import com.maestro.ai.ui.theme.springClick
```

> `RoundedCornerShape` import 仍保留 —— `PlaylistCard` 内有一处把"上半部分"裁圆角(`RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)`),改成 20dp 即可,但仍用 `RoundedCornerShape`。

- [ ] **Step 2: For You hint Card(约 233 行)**

把:

```kotlin
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
```

替换为:

```kotlin
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
```

- [ ] **Step 3: `PlaylistCard`(约 337 行起)**

把整个函数替换为:

```kotlin
@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(140.dp)
            .springClick(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column {
            if (playlist.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = playlist.coverUrl,
                    contentDescription = playlist.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MusicNote, null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Text(
                playlist.name,
                modifier = Modifier.padding(8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp
            )
        }
    }
}
```

- [ ] **Step 4: `SongRow`(约 388 行起)**

把整个函数替换为:

```kotlin
@Composable
fun SongRow(song: Song, index: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .springClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Index number
        Text(
            "$index",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp)
        )

        // Cover
        if (song.coverUrl.isNotBlank()) {
            AsyncImage(
                model = song.coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaestroShapes.thumbnail),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaestroShapes.thumbnail)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.MusicNote, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.width(12.dp))

        // Song info
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${song.artist} - ${song.album}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp
            )
        }

        // Play button
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Filled.PlayArrow, "Play",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
```

- [ ] **Step 5: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/recommend/RecommendScreen.kt
git commit -m "feat(ui/recommend): migrate playlist card and song row to theme tokens"
```

---

## Task 11: Player + MiniPlayer

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/player/PlayerScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/player/MiniPlayerBar.kt`

### 11A: `PlayerScreen.kt`

> 现状:封面 280dp `RoundedCornerShape(20.dp)`(72 行),一个 IconButton + 一个 FilledIconButton(没有 spring 反馈但用了 `IconButton` 自带 ripple)。

- [ ] **Step 1: import 调整**

去掉:

```kotlin
import androidx.compose.foundation.shape.RoundedCornerShape
```

加上:

```kotlin
import com.maestro.ai.ui.theme.MaestroShapes
```

`CircleShape` 仍保留 —— Play/Pause 大圆按钮还在用。

- [ ] **Step 2: 替换封面圆角(约 72 行)**

把:

```kotlin
                modifier = Modifier
                    .size(280.dp)
                    .clip(RoundedCornerShape(20.dp)),
```

替换为:

```kotlin
                modifier = Modifier
                    .size(280.dp)
                    .clip(MaestroShapes.albumLarge),
```

- [ ] **Step 3: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

> 不再改 PlayerScreen 的其他地方。Slider 颜色已通过 `MaterialTheme.colorScheme.primary` 走 token,不需要改。前/后切歌的 IconButton 保留默认 ripple(系统 IconButton 在深紫底上 ripple 不刺眼,且用 `springClick` 替换 IconButton 会失去 a11y label;权衡后保留)。

### 11B: `MiniPlayerBar.kt`

> 现状:
> - MiniPlayerBar 整体 `background(surfaceVariant)`(38 行),要改成 glass。
> - 封面 `RoundedCornerShape(8.dp)` → `MaestroShapes.thumbnail`。
> - PlaylistSheet 容器目前是 `containerColor = surface`,要改成 glass(spec § 10)。
> - SongRow 在 sheet 内的封面 `RoundedCornerShape(6.dp)` → `MaestroShapes.thumbnail`。
> - 整条 MiniPlayerBar 的外层 `clickable`(40 行)用 `springClick` 替代。

- [ ] **Step 4: import 调整**

去掉:

```kotlin
import androidx.compose.foundation.clickable
```

加上:

```kotlin
import com.maestro.ai.ui.theme.MaestroShapes
import com.maestro.ai.ui.theme.glassSurface
import com.maestro.ai.ui.theme.springClick
import androidx.compose.ui.graphics.Color
```

- [ ] **Step 5: MiniPlayerBar Column 容器(约 36~40 行)**

把:

```kotlin
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onTap() }
    ) {
```

替换为:

```kotlin
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(cornerRadius = 0.dp)
            .springClick(onClick = onTap)
    ) {
```

- [ ] **Step 6: MiniPlayerBar 封面圆角(约 55 行)**

把:

```kotlin
            AsyncImage(
                model = song.coverUrl, contentDescription = "Album cover",
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
```

替换为:

```kotlin
            AsyncImage(
                model = song.coverUrl, contentDescription = "Album cover",
                modifier = Modifier.size(44.dp).clip(MaestroShapes.thumbnail),
                contentScale = ContentScale.Crop
            )
```

- [ ] **Step 7: PlaylistSheet 容器(约 99 行)**

把:

```kotlin
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
```

替换为:

```kotlin
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaestroShapes.bottomSheetTop,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
```

> 这里**不**直接套 `glassSurface()`,因为 `ModalBottomSheet` 内部接管 elevation/scrim 渲染;改 shape 即可让顶角与新规一致。如果后续视觉上仍想要毛玻璃,可在内部 `Column` 外套 `Modifier.glassSurface()`。

- [ ] **Step 8: PlaylistSheet 内部 SongRow 封面(约 165 行)**

把:

```kotlin
                            if (song.coverUrl.isNotBlank()) {
                                AsyncImage(model = song.coverUrl, contentDescription = null,
                                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                                    contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(10.dp))
                            }
```

替换为:

```kotlin
                            if (song.coverUrl.isNotBlank()) {
                                AsyncImage(model = song.coverUrl, contentDescription = null,
                                    modifier = Modifier.size(36.dp).clip(MaestroShapes.thumbnail),
                                    contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(10.dp))
                            }
```

- [ ] **Step 9: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 10: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/player/PlayerScreen.kt \
        app/src/main/java/com/maestro/ai/ui/player/MiniPlayerBar.kt
git commit -m "feat(ui/player): glass mini player + theme-token shapes"
```

---

## Task 12: `ProfileScreen`

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt`

> 现状:Card `RoundedCornerShape(16.dp)`(52 行),profile nav row 的 Row 用 `clickable`(83 行)。

- [ ] **Step 1: import 调整**

去掉:

```kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
```

加上:

```kotlin
import com.maestro.ai.ui.theme.springClick
```

- [ ] **Step 2: Card 圆角(约 52 行)**

把:

```kotlin
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
```

替换为:

```kotlin
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
```

- [ ] **Step 3: ProfileNavRow 点击(约 83 行)**

把:

```kotlin
@Composable
private fun ProfileNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onClick() }
        .padding(horizontal = 20.dp, vertical = 14.dp),
```

替换为:

```kotlin
@Composable
private fun ProfileNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String, onClick: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().springClick(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 14.dp),
```

- [ ] **Step 4: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/ProfileScreen.kt
git commit -m "feat(ui/profile): migrate profile screen to theme tokens"
```

---

## Task 13: Discover 子页面 — Scene/Prompted/DJ

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/discover/SceneRecScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/discover/PromptedRecScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/discover/DjModeScreen.kt`

> 这三个文件没有硬编码 `Color(0xFF...)`(已查 grep)。改动只是 `RoundedCornerShape(N.dp)` → token。

> **统一映射规则**(每个文件按这个查找替换):
> - `RoundedCornerShape(8.dp)` 用作小元素背景 → `MaterialTheme.shapes.small`(14.dp)。如果原本是 thumbnail-size(40~56dp 容器),改 `MaestroShapes.thumbnail`(10dp)。
> - `RoundedCornerShape(12.dp)` → `MaterialTheme.shapes.medium`(20.dp)。
> - `RoundedCornerShape(16.dp)` → `MaterialTheme.shapes.large`(28.dp)。
> - `RoundedCornerShape(20.dp)` → `MaterialTheme.shapes.large`(28.dp)。
> - `RoundedCornerShape(24.dp)` 或更大 → `MaterialTheme.shapes.extraLarge`(36.dp)。
> - `RoundedCornerShape(6.dp)` 或更小 → `MaestroShapes.thumbnail`(10.dp)。
>
> 同时所有页面顶层根 `clickable`(如有)→ `springClick`,但**保留** `Modifier.clickable {}` 给点击仅做 UI feedback 不重要的场景(滚动列表的 row 通常仍用 clickable;这里不强求,以编译通过 + 视觉一致为准)。

- [ ] **Step 1: SceneRecScreen 替换**

打开文件,搜所有 `RoundedCornerShape(` 出现处,按上面的映射规则替换。如果文件 import 区有 `androidx.compose.foundation.shape.RoundedCornerShape` 但替换完后再无 `RoundedCornerShape(...)` 直接调用,则**删除该 import**;如果还有(例如文件里用到 `RoundedCornerShape(topStart=...)` 等不规则圆角),保留。

需要追加 import(若有用到 `MaestroShapes.thumbnail`):

```kotlin
import com.maestro.ai.ui.theme.MaestroShapes
```

- [ ] **Step 2: PromptedRecScreen 替换**

同上规则。

- [ ] **Step 3: DjModeScreen 替换**

同上规则。

- [ ] **Step 4: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: 视觉烟测**

`./gradlew installDebug`,进入 Discover → 三个子页面看一遍:卡片圆角应该明显比原来更圆,所有文本仍清晰、布局没有错位。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/discover/SceneRecScreen.kt \
        app/src/main/java/com/maestro/ai/ui/discover/PromptedRecScreen.kt \
        app/src/main/java/com/maestro/ai/ui/discover/DjModeScreen.kt
git commit -m "feat(ui/discover): migrate Scene/Prompted/DJ screens to shape tokens"
```

---

## Task 14: Profile 子页面 + Components

**Files:**
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/SettingsScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/LocalMusicScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/RecentPlaysScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/WeeklyReportScreen.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/components/PortraitDashboard.kt`
- Modify: `app/src/main/java/com/maestro/ai/ui/profile/components/WeeklyReportCard.kt`

> **重要保留点(SettingsScreen)**:
> - `Color(0xFFC62828)` 在 4 处用作"未授予 MANAGE_EXTERNAL_STORAGE 警告条"的色。这是 a11y/产品层面的明确警告色,与主题色不可互换(`FluidError = #FF6E8A` 太柔和)。**保留这 4 处**。

- [ ] **Step 1: SettingsScreen 替换 RoundedCornerShape**

按 Task 13 同样的圆角映射规则替换 `RoundedCornerShape(N.dp)`。
**特别**:第 210 行 `RoundedCornerShape(8.dp)`(警告条胶囊)保留 8dp(用于内联小胶囊形态,改 14dp 会撑大破布局),不替换;其他 `RoundedCornerShape` 按规则替换。
**Color(0xFFC62828)** 全部保留。

- [ ] **Step 2: LocalMusicScreen / RecentPlaysScreen / WeeklyReportScreen 替换**

按 Task 13 圆角映射规则。

- [ ] **Step 3: components/PortraitDashboard.kt + components/WeeklyReportCard.kt 替换**

按 Task 13 圆角映射规则。

- [ ] **Step 4: 编译**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: lint**

Run: `./gradlew :app:lintDebug`
Expected: 0 error。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/maestro/ai/ui/profile/SettingsScreen.kt \
        app/src/main/java/com/maestro/ai/ui/profile/LocalMusicScreen.kt \
        app/src/main/java/com/maestro/ai/ui/profile/RecentPlaysScreen.kt \
        app/src/main/java/com/maestro/ai/ui/profile/WeeklyReportScreen.kt \
        app/src/main/java/com/maestro/ai/ui/profile/components/PortraitDashboard.kt \
        app/src/main/java/com/maestro/ai/ui/profile/components/WeeklyReportCard.kt
git commit -m "feat(ui/profile): migrate profile sub-pages to shape tokens"
```

---

## Task 15: 终扫 + 验收

**Files:** 无写入 — 这是一个清扫任务。

- [ ] **Step 1: 全量 grep 残留硬编码颜色**

```bash
grep -rnE "Color\(0xFF" app/src/main/java/com/maestro/ai/ui/ | grep -v "/theme/Color.kt" | grep -v "ShareCardSheet.kt" | grep -v "0xFFC62828"
```

Expected: **空输出**(只有 `theme/Color.kt`、`ShareCardSheet.kt` 的产品色,以及 `SettingsScreen.kt` 的警告红 `0xFFC62828` 被允许保留)。
如果有其他文件残留,按 Task 13 的规则补一次替换并 commit。

- [ ] **Step 2: 全量 grep 残留 RoundedCornerShape 直接调用**

```bash
grep -rnE "RoundedCornerShape\([0-9]+\.dp\)" app/src/main/java/com/maestro/ai/ui/ | grep -v "/theme/" | grep -v "topStart" | grep -v "topEnd"
```

期望在 `RecommendScreen.kt` 内还能见到 `RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)`(故意保留的不规则圆角)、以及 `SettingsScreen.kt` 第 210 行的 `RoundedCornerShape(8.dp)` 警告胶囊。
其它若有意外残留,补替换。

- [ ] **Step 3: 编译 + lint**

```bash
./gradlew :app:assembleDebug && ./gradlew :app:lintDebug
```

Expected: BUILD SUCCESSFUL × 2,lint 0 error。

- [ ] **Step 4: 视觉验收**

`./gradlew installDebug`,人工走查 spec § 11 验收清单:

1. 三个 tab 共享深紫宇宙背景 + 慢呼吸(Profile tab 静止)。
2. Recommend / Discover / Profile 大标题 Bold 26sp + 微负字距。
3. MiniPlayerBar 与 PlaylistSheet 是毛玻璃质感(API 31+ 真模糊,以下半透明回退)。
4. Discover 三张卡片为同色相不同切片的青→紫→粉。
5. 任一按钮按下时有 0.96 → 1.0 spring 反馈(用了 `springClick` 的位置:三张 FeatureCard、PlaylistCard、SongRow、Profile nav row、MiniPlayerBar 整体),无 ripple。
6. 启动器 Logo:深紫渐变底 + 渐变 M 笔画(青→紫→粉) + 右脚白色光点 + 粉色光晕外圈。
7. 现有功能(Recommend / Discover / Profile / Player / SceneRec / ChatRec / DjMode / LocalMusic / Settings / Weekly Report / Share Card)行为不变。

- [ ] **Step 5: Commit(若 Step 1/2 有补漏改动)**

```bash
git add -p
git commit -m "chore(ui): final sweep — replace residual hardcoded color/shape"
```

否则跳过。

---

## 执行顺序与依赖

```
1 → 2 → 3 → 4 → 5 → 6
                    ↓
        7(Logo,可与 8+ 并行)
                    ↓
         8 → 9 → 10 → 11 → 12 → 13 → 14 → 15
```

Task 1–6 必须严格串行(每个 task 都引入下一个所需的 token)。Task 7 可在 Task 6 之后任意时点做,与 8+ 互不依赖。Task 8 之后按编号顺序串行执行,每个 task 是一个独立 commit。

## 风险与回退

| 风险 | 缓解 |
|---|---|
| `RenderEffect.createBlurEffect` 在某些 GPU 驱动下表现异常 | `glassSurface` 已对 API <31 提供 tint-only 回退;若在 31+ 真机上仍有问题,在 `glassSurface` 内追加机型黑名单(暂未发现已知问题) |
| `bloomBackground` 的 InfiniteTransition 在低端机滚动时可能掉帧 | 已用 Modifier `drawBehind` 单层绘制,不创建 offscreen layer。若仍有问题,把 `breathing` 默认改 false |
| Logo Adaptive icon 在第三方启动器边缘裁切 | M 笔画完全在 72×72 安全区内,棒头光点距右脚边缘 ≥4px |
| token 替换遗漏 | Task 15 Step 1/2 用 grep 兜底 |
| 编译某个中间步骤失败 | 每个 task 独立 commit,直接 `git revert` 该 task 的 commit 即可,不影响其他 task |

---
