# Glassy Fluid 全应用主题翻新 + Logo 重做 — 设计稿

**日期**:2026-06-16
**作者**:brainstorming session
**状态**:已通过 brainstorming 评审,等待 implementation plan

---

## 1. 背景与目标

当前 `ui/theme/Theme.kt` 是 Material 3 默认骨架,色板是占位级深紫;启动器 Logo 是占位级纯紫底白色音符 path。整体看起来像未完工的脚手架,没有"音乐 / AI" 气质。

本次只做 **视觉语言层** 的翻新,不动业务逻辑、不动页面布局,仅把全局 Theme 翻新成 **Google Fluid(Glassy 变体)** 风:深空底色 + 毛玻璃 surface + 渐变 bloom 背景 + 弹簧反馈;同步把 Logo 换成"指挥棒挥动出来的渐变流光波(M 形态)"。

## 2. 范围

### In scope
- 重写 `ui/theme/Theme.kt`,新增 5 个 theme 子文件:`Color.kt` / `Shape.kt` / `Type.kt` / `Motion.kt` / `Modifiers.kt`
- 强制深色;移除浅色 ColorScheme
- 全应用 Compose 文件按"硬编码 → token"方式微调(不重写布局)
- 三个 reusable Modifier:`glassSurface()` / `bloomBackground()` / `springClick()`
- Discover 三张 FeatureCard 的渐变统一为"主渐变切片"(色相统一)
- 重做 Logo:`drawable/ic_launcher_foreground.xml` + `drawable/ic_launcher_background.xml`
- 清理 minSdk 26 已不需要的 PNG mipmap launcher 后备(若存在)

### Out of scope
- 不重写任何 Screen 布局 / 信息架构 / 路由
- 不引入第三方字体(沿用系统默认)
- Logo 不做动效(adaptive icon 是静态资源)
- 不引入 Material Expressive 库 / dynamic color(Material You 取色)
- 不为浅色主题做适配(强制 dark)
- 不做 LazyColumn 项级动画 / 转场动效定制
- 不动 `ai/`、`data/`、`player/`、`Strings.kt`、Manifest、Gradle 配置

## 3. 视觉语言决策摘要

| 决策点 | 选择 |
|---|---|
| 风格方向 | **Glassy Fluid**(毛玻璃 + 渐变发光 + 流体感) |
| Logo 形态 | **A2 清 M**:渐变流光 M 笔画 + 右脚指挥棒发光点 |
| 主题模式 | **强制深色**,不为浅色适配,不跟随系统 |
| 动效力度 | **轻度**:背景慢呼吸 + 按钮 spring scale,不做 orb 旋转 / 列表项动画 |
| 范围 | **全应用主题翻新**:重写 Theme,所有页面通过 token 自动获得新风,不重写布局 |

## 4. 整体架构

延续项目"无 ViewModel + 单例 + Compose state"风格,Theme 单一来源:

```
app/src/main/java/com/maestro/ai/ui/theme/
├─ Color.kt        ← Glassy Fluid 色板常量 + Brush
├─ Shape.kt        ← Material 3 ShapeScheme + MaestroShapes 语义 token
├─ Type.kt         ← Typography(字号/字重/letterSpacing)
├─ Motion.kt       ← Spring/Tween/breath token
├─ Modifiers.kt    ← glassSurface() / bloomBackground() / springClick()
└─ Theme.kt        ← MaestroTheme(强制 dark,装配上述所有 token)
```

`MainActivity` 已经包了 `MaestroTheme {}`,无需更换 wrapper。所有 Compose 文件通过引用 `MaterialTheme.colorScheme.*` / `MaterialTheme.shapes.*` 自动继承新 token。

## 5. 色板(Glassy Fluid Dark)

所有颜色定义在 `Color.kt`,在 `Theme.kt` 装入 `darkColorScheme(...)`。命名采用功能语义。

### 5.1 基础底色(Surface tier)

| Token | 值 | 用途 |
|---|---|---|
| `FluidVoid` | `#06030F` | 屏幕最底层背景(`background`) |
| `FluidAbyss` | `#0E0820` | 一级表面(`surface`) |
| `FluidNebula` | `#1A1033` | 二级表面 / `surfaceVariant` |
| `FluidGlass` | `Color.White.copy(alpha = 0.08f)` | 毛玻璃 surface tint |
| `FluidGlassBorder` | `Color.White.copy(alpha = 0.12f)` | 毛玻璃描边 |

### 5.2 主色(Brand & Accent)

| Token | 值 | 用途 |
|---|---|---|
| `FluidPrimary` | `#B388FF` | `primary` —— 按钮、进度条、active 图标 |
| `FluidPrimaryContainer` | `#3D2B6A` | `primaryContainer` —— 选中胶囊背景 |
| `FluidAccent` | `#FF7EB8` | `secondary` —— 强调点、Logo 棒头光 |
| `FluidCyan` | `#00E0FF` | `tertiary` —— 渐变冷端、Slider 起点 |

### 5.3 文本与轮廓

| Token | 值 | 用途 |
|---|---|---|
| `FluidText` | `#F2EBFF` | `onBackground` / `onSurface` |
| `FluidTextDim` | `#9C8FB8` | `onSurfaceVariant` |
| `FluidOutline` | `#3A2E5C` | `outline` |
| `FluidError` | `#FF6E8A` | `error` |

### 5.4 渐变(Brush 形式,不进入 ColorScheme)

| Token | 内容 | 用途 |
|---|---|---|
| `FluidPrimaryGradient` | linear 横向 `#00E0FF → #B388FF → #FF7EB8` | Logo 笔画、Slider active、FeatureCard |
| `FluidBloom` | radial(20%, 0%):`#4A3AFF` 35% → 透明 60% → `#06030F` | 全局根背景的"宇宙发光" |
| `FluidPinkGlow` | radial(80%, 110%):`#FF7EB8` 25% → 透明 | 卡片背后的散射光斑 |

### 5.5 与现有色板的迁移对照

| 旧硬编码 | 新 token |
|---|---|
| `Color(0xFFBB86FC)` | `FluidPrimary` |
| `Color(0xFF03DAC6)` | `FluidCyan` |
| `Color(0xFF1A1A2E)` | `FluidAbyss` |
| `Color(0xFF252540)` | `FluidNebula` |
| `Color(0xFF0D0D0D)` | `FluidVoid` |
| Discover 三对独立渐变(indigo/cyan/amber-red) | 全部统一为 `FluidPrimaryGradient` 的色相切片 |

> Discover 三张 FeatureCard 不再各自一套渐变,而是同一条 `cyan → purple → pink` 主光带的三个截面:Scene Rec 取冷端(青→紫)、Prompted Rec 取居中(紫)、AI Radio DJ 取暖端(紫→粉)。视觉上像同一束光的三个剖面,品牌一致性更强。

## 6. 形状

### 6.1 Material 3 ShapeScheme

| Token | dp | 用途 |
|---|---|---|
| `extraSmall` | `8.dp` | Chip、Badge |
| `small` | `14.dp` | Button、IconButton 容器、Snackbar |
| `medium` | `20.dp` | 列表项 / Song row hover bg / 小卡片 |
| `large` | `28.dp` | Card、FeatureCard、Sheet 顶角 |
| `extraLarge` | `36.dp` | Player 大卡、专辑封面、Logo squircle |

### 6.2 额外语义 Shape token(`Shape.kt` 中作为常量)

| 名称 | 形状 | 适用 |
|---|---|---|
| `MaestroShapes.thumbnail` | `RoundedCornerShape(10.dp)` | 列表小封面(40~56dp) |
| `MaestroShapes.albumLarge` | `RoundedCornerShape(28.dp)` | Player 280dp 大封面 |
| `MaestroShapes.glassPill` | `RoundedCornerShape(28.dp)` | 大胶囊按钮 |
| `MaestroShapes.bottomSheetTop` | `RoundedCornerShape(topStart=28.dp, topEnd=28.dp)` | PlaylistSheet |

**全局规则**:容器圆角整体放大一档(8→14, 12→20, 14→20, 20→28),thumbnail 例外保持 10dp。

## 7. Typography

不引入第三方字体,沿用系统默认 + 中文 fallback。修改字号 / 字重 / 字间距:

| Style | size / weight / letterSpacing | 用途 |
|---|---|---|
| `headlineMedium` | 26sp / Bold / -0.3sp | 页面大标题 |
| `titleLarge` | 20sp / SemiBold / 0sp | Player 歌名 |
| `titleMedium` | 17sp / SemiBold / 0sp | section 标题 |
| `bodyLarge` | 15sp / Medium / 0sp | 列表 / Profile 主文本 |
| `bodyMedium` | 14sp / Regular / 0sp | 歌名 / 卡片描述 |
| `bodySmall` | 12sp / Regular / 0.2sp | 副标题 / 索引 |
| `labelLarge` | 13sp / SemiBold / 0.4sp | 按钮文字 |
| `labelSmall` | 11sp / Medium / 0.5sp | 元数据 |

> 关键差异:headline 字重升 Bold + 微负字距,呼应 Pixel/Discover 风的"沉"。

## 8. 动效

> 力度:**轻度**(已确认)。

### 8.1 `Motion.kt`

```kotlin
object MaestroMotion {
    val springBouncy = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,  // 0.5
        stiffness = Spring.StiffnessMediumLow            // 400
    )
    val tweenSmooth = tween<Float>(durationMillis = 280, easing = FastOutSlowInEasing)
    const val breathDuration = 6_000  // 6 秒一周期
}
```

### 8.2 三个 Modifier

#### `Modifier.glassSurface(cornerRadius: Dp = 28.dp, tintAlpha: Float = 0.08f, borderAlpha: Float = 0.12f)`

毛玻璃。默认圆角对齐 `MaterialTheme.shapes.large`(28dp)。
- 签名:`fun Modifier.glassSurface(cornerRadius: Dp = 28.dp, tintAlpha: Float = 0.08f, borderAlpha: Float = 0.12f): Modifier`
- **API ≥ 31**:`graphicsLayer { renderEffect = BlurEffect(20f, 20f, TileMode.Clamp) }` 之上叠 `FluidGlass` tint + 1dp `FluidGlassBorder` 描边。
- **API 26–30**(我们的 minSdk 26):仅 `tintAlpha = 0.12` 白色 + 描边,不模糊。
- 通过 `Build.VERSION.SDK_INT` 分支选择。
- 不强制 `clip`,调用方决定。

应用点:`MiniPlayerBar`、`PlaylistSheet`、Player 顶部 "Now Playing" 条、Discover 三张 FeatureCard。

#### `Modifier.bloomBackground(bloomColor, glowColor, breathing)`

根背景宇宙发光,带慢呼吸。
- 用 `Canvas` 绘制两个径向 gradient:bloom 中心 `(20%, 0%)`、glow 中心 `(80%, 110%)`(屏幕外)。
- 呼吸用 `rememberInfiniteTransition` + `tween(6_000, repeatMode = Reverse)`,透明度 0.85 ↔ 1.0。
- `breathing = false` 时静止(用于 Profile 等不需要喧宾夺主的 tab)。

应用点:`MainScreen` 根层 —— 所有 tab 共享,LazyColumn 透明背景叠在上面。Profile tab 及其全部子路由(`profile/*`)关闭 breathing。

#### `Modifier.springClick(enabled, onClick)`

按下 spring scale `1.0 → 0.96 → 1.0`。
- 内部用 `Animatable<Float>` + `pointerInput { detectTapGestures(...) }`。
- 替换 `Modifier.clickable {}`,**不保留默认 ripple**(ripple 与 Glassy Fluid 不搭)。

应用点:三个 FeatureCard、PlaylistCard、Refresh IconButton、Player 大圆 play/pause 按钮、Profile 列表行、SongRow。

### 8.3 不做的事(明确边界)

- 转场动画:沿用 Navigation Compose 默认。
- LazyColumn 不上 `animateItemPlacement()`。
- Logo 不旋转、不呼吸。
- 不切主题、不动态取色。

## 9. Logo 资源化方案(A2 清 M)

### 9.1 `drawable/ic_launcher_background.xml` —— 径向渐变深紫底

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr xmlns:aapt="http://schemas.android.com/aapt"
                   name="android:fillColor">
            <gradient android:type="radial"
                android:centerX="32" android:centerY="32"
                android:gradientRadius="86">
                <item android:offset="0.0" android:color="#FF2A1A4D"/>
                <item android:offset="1.0" android:color="#FF0A0420"/>
            </gradient>
        </aapt:attr>
    </path>
</vector>
```

### 9.2 `drawable/ic_launcher_foreground.xml` —— M 笔画 + 棒头光点

Adaptive icon 安全区是 viewport 中央 72×72(viewportWidth=108, 四周 18 是裁切区)。把 SVG `0..100` 重映射到 `18..90`(× 0.72 + 18)。

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">

    <!-- M 笔画(渐变描边) -->
    <path
        android:pathData="M36.72,71.28 Q45.36,32.4 54,58.32 Q62.64,32.4 71.28,71.28"
        android:strokeWidth="6"
        android:strokeLineCap="round"
        android:fillColor="@android:color/transparent">
        <aapt:attr xmlns:aapt="http://schemas.android.com/aapt"
                   name="android:strokeColor">
            <gradient android:type="linear"
                android:startX="36" android:startY="54"
                android:endX="72"  android:endY="54">
                <item android:offset="0.0" android:color="#FF00E0FF"/>
                <item android:offset="0.55" android:color="#FFB388FF"/>
                <item android:offset="1.0" android:color="#FFFF7EB8"/>
            </gradient>
        </aapt:attr>
    </path>

    <!-- 棒头光点(右脚) -->
    <path
        android:pathData="M71.28,71.28 m -5,0 a 5,5 0 1,0 10,0 a 5,5 0 1,0 -10,0"
        android:fillColor="#FFFFFFFF"/>

    <!-- 棒头外圈光晕 -->
    <path
        android:pathData="M71.28,71.28 m -8,0 a 8,8 0 1,0 16,0 a 8,8 0 1,0 -16,0"
        android:strokeWidth="1.4"
        android:strokeColor="#B3FF7EB8"
        android:fillColor="@android:color/transparent"/>
</vector>
```

数值由 SVG 坐标 `0..100` × 0.72 + 18 = `18..90` 推导而来。实现时若启动器形状裁切到笔画,允许 ±1px 微调 strokeWidth / 圆点半径。

### 9.3 adaptive 入口不变

`mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml` 已经引用 `@drawable/ic_launcher_background` 和 `@drawable/ic_launcher_foreground`,**不改**。新 drawable 直接生效。

### 9.4 PNG 后备清理

minSdk 26,所有版本都支持 adaptive icon。若 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher*.png` 仍存在,执行清理(可选,不影响功能,只清残留)。

## 10. 文件 diff 清单

### 新增文件

| 文件 | 用途 |
|---|---|
| `ui/theme/Color.kt` | 色板常量 + Brush |
| `ui/theme/Shape.kt` | ShapeScheme + `MaestroShapes` |
| `ui/theme/Type.kt` | Typography |
| `ui/theme/Motion.kt` | Spring/Tween/breath token |
| `ui/theme/Modifiers.kt` | `glassSurface() / bloomBackground() / springClick()` |

### 重写

| 文件 | 改动 |
|---|---|
| `ui/theme/Theme.kt` | 删除 `LightColorScheme`、`isSystemInDarkTheme()`;装配新 token;强制 dark |
| `res/drawable/ic_launcher_background.xml` | 径向渐变深紫底 |
| `res/drawable/ic_launcher_foreground.xml` | M 笔画 + 棒头光点 |

### 微调(token 替换,无业务逻辑改动)

| 文件 | 改动 |
|---|---|
| `ui/MainScreen.kt` | `Scaffold` 根层叠 `bloomBackground(breathing = currentRoute?.startsWith("profile") != true)`;`NavigationBar` + `MiniPlayerBar` 套 `glassSurface(...)` |
| `ui/discover/DiscoverScreen.kt` | 三张 FeatureCard 渐变统一 `FluidPrimaryGradient` 切片;圆角 → `shapes.large`;`clickable` → `springClick` |
| `ui/recommend/RecommendScreen.kt` | `PlaylistCard` 圆角 → `shapes.medium`;`SongRow` thumbnail → `MaestroShapes.thumbnail`;`clickable` → `springClick` |
| `ui/profile/ProfileScreen.kt` | 圆角 → `shapes.large`;profile nav row `clickable` → `springClick` |
| `ui/player/PlayerScreen.kt` | 280dp 封面 → `MaestroShapes.albumLarge`;Slider 颜色保持(已走 token) |
| `ui/player/MiniPlayerBar.kt` | 容器 `glassSurface(cornerRadius = 0.dp)`;`PlaylistSheet` `containerColor` 改 glass |
| `ui/discover/SceneRecScreen.kt` / `PromptedRecScreen.kt` / `DjModeScreen.kt` | 替换硬编码颜色和圆角(每个 5–10 行) |
| `ui/profile/SettingsScreen.kt` / `LocalMusicScreen.kt` / `RecentPlaysScreen.kt` / `WeeklyReportScreen.kt` 及 `components/*` | 同上,纯 token 替换 |

### 删除(可选)

| 文件 | 原因 |
|---|---|
| `res/mipmap-*/ic_launcher*.png`(若存在) | minSdk 26 全部走 adaptive icon |

### 不动

`ai/`、`data/`、`player/MusicPlayerManager.kt`、`Strings.kt`、`AndroidManifest.xml`、`build.gradle.kts`、`gradle/libs.versions.toml`。

## 11. 验收标准

1. `./gradlew assembleDebug` 编译通过、`./gradlew lintDebug` 0 error。
2. 启动 app 视觉:
   - 三个 tab 共享深紫宇宙背景 + 慢呼吸(Profile tab 静止)。
   - Recommend / Discover / Profile 大标题 Bold 26sp + 微负字距。
   - MiniPlayerBar 与 PlaylistSheet 是毛玻璃质感(API 31+ 真模糊,以下半透明回退)。
   - Discover 三张卡片为同色相不同切片的青→紫→粉。
   - 任一按钮按下时有 0.96 → 1.0 spring 反馈,无 ripple。
3. 启动器 Logo 显示为深紫渐变底 + 渐变 M 笔画(青→紫→粉) + 右脚白色光点。圆形 / 方形 / squircle 启动器下都不裁切到 M。
4. 现有功能(Recommend / Discover / Profile / Player / SceneRec / ChatRec / DjMode / LocalMusic / Settings / Weekly Report / Share Card)行为不变。

## 12. 风险与回退

| 风险 | 缓解 |
|---|---|
| `RenderEffect.createBlurEffect` 在某些 GPU 驱动下表现异常 | 已对 API 31+ 才启用模糊;若仍有个别机型问题,可在 `glassSurface()` 内追加机型黑名单 |
| Compose `Canvas` `bloomBackground` + 列表滚动时帧率下降 | 已确认仅 Canvas 单层绘制、不涉及 offscreen layer;如真出现可降为静态(`breathing=false`) |
| Logo Adaptive icon 在第三方启动器(如 Nova、Pixel Launcher)裁切边缘不一致 | M 笔画完全在 72×72 安全区内,棒头光点距右脚边缘 ≥4px;最坏情况启动器再加 1–2px clip,M 仍可读 |
| token 替换遗漏(残留 `Color(0xFF...)` 硬编码) | 实施时用 `grep "Color(0xFF" app/src/main/java` 全量扫描,作为 PR 前 self-check |

## 13. 实施顺序建议

供后续 implementation plan 参考(本设计稿不规定具体步骤分割):

1. 新增 5 个 theme 子文件 + 重写 `Theme.kt`,跑通编译,UI 看起来仍接近原貌但所有 token 已生效。
2. 替换 `MainScreen` 根背景 + `NavigationBar` / `MiniPlayerBar` glass。
3. 按 Screen 文件依次替换硬编码 → token(Discover → Recommend → Player → Profile → 子页)。
4. 替换 Logo 两个 drawable。
5. 清理 PNG launcher 残留(可选)。
6. `assembleDebug` + `lintDebug`,真机走查上述验收清单。

---
