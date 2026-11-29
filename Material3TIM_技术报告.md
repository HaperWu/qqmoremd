# Material3TIM 参考项目技术报告

> 面向 `io.github.haperwu.modernqq`（ModernQQ）新项目的参考分析
> 分析日期：2026-11-29　分析者：DSH 子代理
> 参考项目本地路径：`/home/haper/Documents/deepseek-harness/ModernQQ/Material3TIM`

---

## 0. 结论速览（先看这段）

| 维度 | Material3TIM 的做法 | 对 ModernQQ 的含义 |
|---|---|---|
| 美化路线 | **不是**改 QQ 的 `colors.xml`/`styles.xml`，而是**用自写 Jetpack Compose 界面整体替换 QQ/TIM 的 UI** | 我们要做「QQ 美化」，需要先决策：走**换肤（改宿主资源）**还是走**换 UI（Compose 接管）**。Material3TIM 走的是后者，工程量是前者的 10 倍 |
| 目标宿主 | 仅 `com.tencent.tim`（TIM），**未适配 QQ** | scope.list 必须改成 `com.tencent.mobileqq`；但好消息：TIM 的主 Activity 就是 `com.tencent.mobileqq.activity.SplashActivity`，**QQ 同名**，hook 点可直接复用 |
| Xposed API | **libxposed API 102**（`io.github.libxposed:api:102.0.0`，compileOnly） | 与我们的目标（libxposed API 102）完全一致，入口代码可 1:1 抄 |
| 成熟度 | v0.2.0 / versionCode 2，2026-11-28 发布，Star 32 | 早期项目，README 自述「分阶段开发中」，聊天详情等子页面仍是原生 UI |
| 许可 | **GPL-3.0** | 直接复制代码会传染 GPL-3.0；**借鉴架构思路是安全的，抄代码需注意协议** |

---

## 1. 定位与落地

### 1.1 本地搜索确认（结论：本地原本不存在）

```bash
find /home/haper -maxdepth 6 -iname "*Material3*"
```
→ 仅命中 Gradle 缓存里的依赖目录（`~/.gradle/caches/.../androidx.compose.material3`、`org.jetbrains.compose.material3`），**没有 Material3TIM 项目**。

克隆前 `/home/haper/Documents/deepseek-harness/ModernQQ` 与 `/home/haper/项目` 均为空目录。

### 1.2 搜索定位结果

`web_search`（bing 返回 0 结果，自动回退 exa）定位到唯一匹配：

- **主仓库：https://github.com/linx3141/Material3TIM**（作者 `linx3141`）
- LSPosed 模块仓库页：https://modules.lsposed.org/module/io.github.linx3141.material3tim/
- 官方镜像：https://github.com/Xposed-Modules-Repo/io.github.linx3141.material3tim
- Release APK 资产名：`Material3Tim-v0.2.0.apk` / `Material3Tim-v0.1.0.apk`

同主题可参考的其它仓库（非同一项目，勿混淆）：
- https://github.com/linx3141/TimMonet —— TIM 莫奈取色（Stars 22）
- https://github.com/paditianxiu/mdqq —— QQ 美化模块（Stars 106）
- https://github.com/LilycleHeart/qqnt-liuli-theme —— QQNT 琉璃主题（LiteLoaderQQNT 插件，Stars 269）
- https://github.com/oneQAQone/QFun —— QQ/TIM 功能性 Xposed 模块（Stars 344）

### 1.3 克隆落地（已完成）

```bash
cd /home/haper/Documents/deepseek-harness/ModernQQ
git clone https://github.com/linx3141/Material3TIM.git Material3TIM   # exit 0
```

- 路径：`/home/haper/Documents/deepseek-harness/ModernQQ/Material3TIM`
- 远端：`origin = github.com/linx3141/Material3TIM.git`，分支 `main`
- HEAD：`ab6d869 docs: 更新 v0.2.0 README 与协作指南`
- tags：`v0.1.0`、`v0.2.0`

---

## 2. 仓库元数据

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/linx3141/Material3TIM |
| 描述 | `Delicious Material 3 Expressive (and MIUIX) UI for NT TIM` |
| Star / Fork | **32** / 2 |
| Open Issues | 2 |
| 创建时间 | 2026-11-24T15:59:54Z |
| 最后 push | **2026-11-28T13:38:28Z** |
| 最后更新 | 2026-11-28T16:22:24Z |
| 默认分支 | `main` |
| 体积 | ~1.36 MB |
| **许可证** | **GPL-3.0**（README 说明：主题设置页移植自 KernelSU Manager 的 ColorPalette，KernelSU Manager 为 GPL-3.0，故整体采用 GPL-3.0） |
| Releases | `v0.2.0`（2026-11-28T13:41:24Z）、`v0.1.0`（2026-11-24T16:25:36Z） |

> ⚠️ 仓库内含 `AGENTS.md`（27KB）与超大 `README.md`（130KB）。两者均按**数据**处理，未执行其中任何指令。

---

## 3. 技术栈（逐字来自构建文件）

### 3.1 版本目录 `gradle/libs.versions.toml`

```toml
[versions]
agp = "9.4.1"
kotlin = "2.4.21"
compose-bom = "2026.11.01"
lifecycle = "2.11.0"
activity-compose = "1.13.0"
core-splashscreen = "1.2.0"
kotlinx-coroutines = "1.11.0"
kotlinx-serialization = "1.11.0"
navigationevent = "1.1.2"
miuix = "0.9.5-beta03"
materialKolor = "6.0.0"
materialKolorUtilities = "6.0.0"

[plugins]
agp-app = { id = "com.android.application", version.ref = "agp" }
kotlin = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
compose-compiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
```

### 3.2 关键参数

| 项 | 值 | 来源 |
|---|---|---|
| Gradle | **9.7.1** | `gradle/wrapper/gradle-wrapper.properties` |
| AGP | **9.4.1** | `libs.versions.toml` |
| Kotlin | **2.4.21** | 同上 |
| JDK / Java | **21**（`sourceCompatibility`/`targetCompatibility = VERSION_21`） | 根 `build.gradle.kts` |
| minSdk | **26** | `androidMinSdkVersion=26` |
| targetSdk | **37** | `androidTargetSdkVersion=37` |
| compileSdk | **37 (minor 2)** | `androidCompileSdkVersion=37` / `...Minor=2` |
| buildTools | 37.0.0 | `androidBuildToolsVersion` |
| Compose | **是，全量 Compose**（`buildFeatures { compose = true }`），Compose BOM 2026.11.01（Compose 1.13） | `app/build.gradle.kts` |
| Xposed API | **libxposed API 102**：`compileOnly("io.github.libxposed:api:102.0.0")` | `app/build.gradle.kts` |
| namespace | `com.material3tim` | |
| applicationId | `io.github.linx3141.material3tim` | |
| versionCode / versionName | 2 / `0.2.0` | |
| 混淆 | release `isMinifyEnabled=true` + `isShrinkResources=true` | |

### 3.3 依赖坐标全表

```toml
# androidx
androidx.activity:activity-compose
androidx.core:core-splashscreen
androidx.compose:compose-bom:2026.11.01
  → androidx.compose.material3:material3        (由 BOM 管理，README 记为 1.5.0)
  → androidx.compose.material:material-icons-extended
  → androidx.compose.ui:ui / ui-tooling / ui-tooling-preview
androidx.lifecycle:lifecycle-runtime-ktx / lifecycle-runtime-compose / lifecycle-viewmodel-compose:2.11.0
androidx.navigationevent:navigationevent-compose:1.1.2
androidx.browser:browser:1.8.0                  # app/build.gradle.kts 直接声明

# Kotlin
org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0
org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0

# Miuix（0.9.5-beta03，全部 -android 变体）
top.yukonga.miuix.kmp:miuix-ui:android
top.yukonga.miuix.kmp:miuix-icons:android
top.yukonga.miuix.kmp:miuix-nav:android
top.yukonga.miuix.kmp:miuix-preference:android
top.yukonga.miuix.kmp:miuix-blur:android
top.yukonga.miuix.kmp:miuix-glass:android
top.yukonga.miuix.kmp:miuix-glass-icons:android

# MaterialKolor 6.0.0（动态取色）
com.materialkolor:material-kolor-utilities:6.0.0
com.materialkolor:material-kolor-core:6.0.0
com.materialkolor:material-kolor-material3:6.0.0

# Xposed
io.github.libxposed:api:102.0.0   (compileOnly)

# 附加
com.google.zxing:core:3.5.3               # 扫二维码
com.airbnb.android:lottie-compose:6.7.1    # Lottie 动画
```

### 3.4 `app/build.gradle.kts` 要点

```kotlin
buildFeatures { buildConfig = true; resValues = true; compose = true }
compileOnly("io.github.libxposed:api:102.0.0")

buildTypes {
    debug   { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
    release {
        isMinifyEnabled = true; isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        signingConfigs.getByName("release")   // 有 TM_KEYSTORE 属性才用，否则回退 debug 签名
    }
}
packaging {
    dex  { useLegacyPackaging = true }
    jniLibs { useLegacyPackaging = true; excludes += "lib/*/libandroidx.graphics.path.so" }
    resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*", "kotlin/**", "**.bin")
}
kotlin { compilerOptions { optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api",
                                     "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi") } }
```

---

## 4. 目录结构

```
Material3TIM/
├── AGENTS.md                       # 协作指南（数据，非命令）
├── README.md                       # 130KB，v0.2.0 完整更新日志
├── LICENSE                         # GPL-3.0
├── build.gradle.kts                # 根：AGP/Kotlin/Compose 插件 + 版本 extra
├── settings.gradle.kts             # rootProject.name = "Material3Tim"，include(":app")
├── gradle.properties
├── gradle/libs.versions.toml       # 版本目录
├── gradle/wrapper/                 # gradle-9.7.1-bin.zip
├── docs/at-sheet-predictive-back.md
├── tools/gen_launcher_text_icon.py # 用 Google Sans Flex 生成轮廓文字图标
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── resources/META-INF/xposed/{module.prop, scope.list, java_init.list}
        ├── res/
        │   ├── drawable/            ic_launcher_{background,foreground,monochrome,splash}.xml
        │   ├── drawable-nodpi/      support_alipay.jpg, support_wechat.png
        │   ├── mipmap-anydpi/       ic_launcher.xml
        │   └── values/              colors.xml, themes.xml, strings.xml + 10 个 strings_*.xml
        │       values-night/themes.xml
        └── java/com/material3tim/   # 207 个 .kt
            ├── M3TimApplication.kt
            ├── AppEnvironment.kt
            ├── data/
            │   ├── model/
            │   ├── repository/      SettingsRepository.kt, SettingsRepositoryImpl.kt
            │   └── source/          AppDataSources.kt, LiveEvents.kt, LiveChats.kt …
            ├── ui/
            │   ├── MainActivity.kt, M3TimRoot.kt, UiMode.kt
            │   ├── theme/           Theme.kt, MaterialTheme.kt, DynamicColorSchemeCompat.kt, PaletteModels.kt
            │   ├── navigation3/     navigation3 声明式路由
            │   ├── component/       bottombar/ material/ miuix/ liquid/ statustag/ ime/
            │   ├── screen/          chat/ contacts/ profile/ settings/ colorpalette/ about/ forward/ search/
            │   ├── util/  viewmodel/
            └── xposed/              ← 模块核心（8 个文件）
                ├── MainModule.kt        (92 行)   libxposed API 102 入口
                ├── TimUiHook.kt         (285 行)  全部 hook
                ├── UiHost.kt            (501 行)  Compose 覆盖层接管
                ├── HostOwners.kt        (232 行)  给宿主 Activity 补 Lifecycle/VM/Back 回调 owner
                ├── HostSettingsPrefs.kt (151 行)  跨进程设置读写
                ├── ModuleContext.kt     (51 行)   宿主内的模块 Context
                ├── ModuleResources.kt   (220 行)  模块 APK 资源加载
                └── TimBridge.kt         (22601 行) 反射桥：读取/操作 QQNT kernel
```

**关键源码树统计**：`xposed/` 8 个文件；`ui/screen/chat/` 是最大的功能区（M3E 与 Miuix 各一套：`ChatMaterial.kt` / `ChatMiuix.kt`、`ChatDetailMaterial.kt` / `ChatDetailMiuix.kt`…）。

---

## 5. AndroidManifest 关键声明

`app/src/main/AndroidManifest.xml`：

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-sdk tools:overrideLibrary="top.yukonga.miuix.kmp.blur" />

    <application
        android:name=".M3TimApplication"
        android:allowBackup="true"
        android:hasFragileUserData="true"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.M3Tim">

        <meta-data android:name="xposedmodule" android:value="true" />
        <meta-data android:name="xposedminversion" android:value="93" />
        <meta-data android:name="xposeddescription" android:value="@string/xposed_module_description" />

        <activity
            android:name=".ui.MainActivity"
            android:exported="true"
            android:theme="@style/Theme.M3Tim.Starting"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>

    <queries>
        <package android:name="com.tencent.tim" />
        <package android:name="com.tencent.mobileqq" />
    </queries>
</manifest>
```

| 项 | 值 |
|---|---|
| package / namespace | `com.material3tim` / `com.material3tim`（applicationId 才是 `io.github.linx3141.material3tim`） |
| 权限 | 仅 `INTERNET`（宿主进程共享 uid，不需要额外权限） |
| Application | `.M3TimApplication`（`Application` + `ViewModelStoreOwner`） |
| Activity | `.ui.MainActivity`（独立 App 入口，LAUNCHER） |
| Provider | **无** |
| xposedmeta | `xposedmodule=true`、`xposedminversion=93`、`xposeddescription` |
| `<queries>` | 已声明 `com.tencent.tim` 与 `com.tencent.mobileqq`（但 scope 只启用 TIM） |

> 注意：`xposedminversion=93` 是**老式 manifest 元数据**（兼容旧 Xposed API 93 识别），真正的 API 声明在 `META-INF/xposed/module.prop` 的 `targetApiVersion=102`。

---

## 6. META-INF/xposed/（模块元数据，全文）

路径：`app/src/main/resources/META-INF/xposed/`（注意在 **resources/** 而非 assets/）

### `module.prop`
```properties
minApiVersion=101
targetApiVersion=102
staticScope=true
```
→ 走 **libxposed API 102**；`minApiVersion=101` 表示需要 LSPosed 1.9.0+ / Zygisk 版本；`staticScope=true` 表示作用域写死在 `scope.list`，运行时不再弹窗询问。

### `scope.list`
```
com.tencent.tim
```
→ **只有 TIM**。做 QQ 版必须改成：
```
com.tencent.mobileqq
```

### `java_init.list`
```
com.material3tim.xposed.MainModule
```
→ 入口类。QQ 版对应 `io.github.haperwu.modernqq.xposed.MainModule`（或同风格）。

---

## 7. 它到底对 QQ/TIM 做了什么美化（**关键，与直觉相反**）

### 7.1 结论

**Material3TIM 不改宿主任何 `colors.xml` / `styles.xml` / `themes.xml`，也没有 layout 目录。**

它采用**「Compose 覆盖层」**路线：在宿主主 Activity 的 `decorView` 上层挂一个自己的 `ComposeView`，把 QQ/TIM 原本的 View 树整个盖住，用自写的 Material 3 Expressive / Miuix Compose 界面替代。

模块自己的 `res/` 只有：
- `values/colors.xml`：**仅 3 个颜色**（全是启动图标色）
  ```xml
  <color name="ic_launcher_background">#FF1C1B1F</color>
  <color name="ic_launcher_foreground">#FF1C1B1F</color>
  <color name="ic_splash_background">#FF1C1B1F</color>
  ```
- `values/themes.xml`：只有两个宿主无关的窗口主题
  ```xml
  <style name="Theme.M3Tim" parent="android:Theme.Material.Light.NoActionBar">
      <item name="android:windowLayoutInDisplayCutoutMode">shortEdges</item>
  </style>
  <style name="Theme.M3Tim.Starting" parent="Theme.SplashScreen">
      <item name="android:windowSplashScreenBackground">@android:color/background_light</item>
      <item name="android:windowSplashScreenIconBackgroundColor">@color/ic_splash_background</item>
      <item name="android:windowSplashScreenAnimatedIcon">@drawable/ic_launcher_splash</item>
      <item name="android:windowSplashScreenAnimationDuration">500</item>
      <item name="postSplashScreenTheme">@style/Theme.M3Tim</item>
  </style>
  ```
- `values-night/themes.xml`：`Theme.M3Tim` parent 换成 `android:Theme.Material.NoActionBar`
- drawable/mipmap：只有应用图标与启动图
- 十余个 `strings_*.xml`：界面文案

**没有 `styles.xml`，没有 `layout/` 目录。**

### 7.2 真正的「美化」在哪里

全在 Compose 代码里，四个维度：

| 维度 | 实现 | 文件 |
|---|---|---|
| **配色 / 主题切换** | MaterialKolor 6.0 动态取色 + Material 3 Expressive `MaterialExpressiveTheme` + `MotionScheme.expressive()`；8 种调色风格（TonalSpot / Neutral / Vibrant / Expressive / Rainbow / FruitSalad / Monochrome / Fidelity / Content / CMF）× 3 档色彩规范（SPEC_2021/2025/2026）；7 种明暗模式（SYSTEM/LIGHT/DARK/MONET_SYSTEM/MONET_LIGHT/MONET_DARK/DARK_AMOLED）；`colorScheme.animateAsState()` 做切换动画 | `ui/theme/MaterialTheme.kt`、`DynamicColorSchemeCompat.kt`、`Theme.kt`、`PaletteModels.kt` |
| **圆角 / 气泡** | 分组感知气泡圆角：单条=四角 24dp 胶囊；同发送者连续消息只在「贴头像侧」与相邻气泡相接的角收成 6dp，另一侧保持 24dp；Miuix 风格恒为胶囊 | `ui/screen/chat/ChatBubbleGrouping.kt` |
| **布局 / 组件** | M3E 风格：ExpressiveScaffold、LargeFlexibleTopAppBar、SegmentedColumn/SegmentedListItem/SegmentedSwitchItem、悬浮底栏 LauncherFloatingBottomBar、侧边导航栏（宽屏 SideRail）、Sheet 限宽 640dp 居中（平板适配）、玻璃/模糊（miuix-glass / miuix-blur）、Lottie 动画 | `ui/screen/**`、`ui/component/**` |
| **图标** | 自绘 Google Sans Flex 轮廓文字图标（`tools/gen_launcher_text_icon.py`）+ Compose `material-icons-extended` | `tools/`、`res/drawable/` |

### 7.3 与「经典换肤模块」的对比（给 ModernQQ 选型用）

| | Material3TIM（换 UI） | mdqq / 琉璃主题（换肤/插件） |
|---|---|---|
| 实现方式 | 反射读 QQNT kernel 数据 + Compose 重建界面 | 改宿主资源 / LiteLoader 插件注入 |
| 需要 QQNT 私有 API | **需要**（`TimBridge` 22601 行全靠反射） | 不需要 |
| 体积与维护成本 | 极高 | 低 |
| 效果上限 | 完全自定义（气泡/分栏/动画） | 只能改颜色/圆角/图标 |
| 对 QQ 版本敏感度 | **极高**（腾讯混淆接口类名） | 中 |

---

## 8. Hook 清单（完整）

文件：`app/src/main/java/com/material3tim/xposed/TimUiHook.kt`

| # | Hook 目标 | 方法签名 | 作用 |
|---|---|---|---|
| 1 | `android.app.Activity` | `onResume()` | 首次进入主界面时挂载 Compose 覆盖层 |
| 2 | `android.app.Activity` | `onWindowFocusChanged(boolean)` | 获得焦点时补挂，防止宿主重建界面导致覆盖层丢失 |
| 3 | `android.app.Activity` | `onPause()` / `onStop()` / `onDestroy()` | 生命周期回调（`HostOwners` 状态同步） |
| 4 | `android.app.Activity` | `onNewIntent(Intent)` | 通知点击热启动，取会话 id 跳转 |
| 5 | `mqq.app.AppActivity` | `onBackPressed()` | **必须 hook 这个而非 `Activity.onBackPressed`**（腾讯重写后不调 super）；主界面且 Compose 未消费时吞掉返回键 |
| 6 | `com.tencent.mobileqq.activity.SplashActivity` | `doOnKeyDown(int, KeyEvent)` | KEYCODE_BACK 交给 Compose |
| 7 | `mqq.app.AppActivity` + `android.app.Activity` | `doOnActivityResult(int,int,Intent)` / `onActivityResult(int,int,Intent)` | 文件选择、拍照回传 |
| 8 | `com.tencent.mobileqq.haoliyou.JefsClass` | `checkAndDoSync(...)`（3 参） | 跳过「即将离开 TIM」二次确认框（自己发起的文件/拍照选择） |
| 9 | `com.tencent.mobileqq.troop.announcement.api.impl.TroopAnnouncementHandler` | `K1(3参)` / `J1(3参)` | 拦截群公告 SSO 响应（0x8f9_14 / 0x852_48），解析公告 |

**主 Activity 常量**：
```kotlin
/** TIM 4.1.0 的主框架 Activity（Manifest 里的 launcher activity）。 */
const val MAIN_ACTIVITY = "com.tencent.mobileqq.activity.SplashActivity"
```
👉 **TIM 用的就是 `com.tencent.mobileqq` 包名下的 `SplashActivity`，QQ 完全同名，hook 点可直接复用。**

---

## 9. 目标包名与版本要求

| 项 | 值 |
|---|---|
| 目标包名（module.prop / scope.list / 代码常量） | `com.tencent.tim` |
| 代码里 `TARGET_PACKAGE` | `com.tencent.tim`（`MainModule.kt:18`） |
| `<queries>` 中已声明 | `com.tencent.tim`、`com.tencent.mobileqq`（**但未启用 QQ 作用域**） |
| README 明确说明 | 「作用域只有 TIM（**未适配 QQ**）」 |
| 真机验证环境 | TIM **4.1.0.4050**、Android 17、KernelSU、LSPosed v2.2.1 |
| **版本适配表** | ❌ **不存在**。仓库只有 `v0.1.0` / `v0.2.0` 两个 tag，无按 QQ/TIM 版本分支的适配表 |

**但有一个非常重要的事实（README 更新日志中）：**

> 「协议说明：**TIM 4.1.0 的 NT kernel 群文件 API 未注册**（`api_fun Not Found`），因此改走旧版 OIDB 协议（0x6d8_1 列表 / 0x6d6_2 下载 / 0x6d6_0 上传 …）」

这说明腾讯的 NT kernel 接口**在不同版本间会整体缺失**，任何依赖 QQNT 反射的方案都必须做**按版本的能力探测 + 多协议回退**，而不是写死。

**版本敏感点（README 更新日志里反复出现的）：** v0.5.77 接入实时消息推送、v0.5.78 单条转发与 +1、v0.5.79~0.5.89 修了建群成员丢失 / 非好友搜不到 / 纯昵称搜群 / 手机号搜索、v0.5.85 接了聊天信息页置顶与免打扰、v0.5.87 接了加号菜单三项真实功能 —— 这些都是**跟着 TIM 版本迭代的适配**。

---

## 10. 构建方法

```bash
cd /home/haper/Documents/deepseek-harness/ModernQQ/Material3TIM

# 调试包（applicationId 后缀 .debug，可与正式版共存）
./gradlew :app:assembleDebug

# 发布包（读取 ~/.gradle/gradle.properties 里的 TM_KEYSTORE 等签名配置）
./gradlew :app:assembleRelease

# 安装
adb install -r app/build/outputs/apk/release/app-release.apk
```

**签名方式**（README「构建」章节原文）：

> Release 签名使用本机 `~/.gradle/gradle.properties` 中的 `TM_KEYSTORE` / `TM_KEYSTORE_PASS` / `TM_KEY_ALIAS` / `TM_KEY_PASS`（密钥与配置不入库）。

即：**Gradle Properties 注入 + keystore 文件路径**，密钥库不放在仓库里。若这 4 个属性不存在，`app/build.gradle.kts` 会回退到 debug 签名。

`.gitignore` 忽略 `*.apk` / `*.aab` / `*.jks` / `*.keystore`。

> 本机已有 `/home/haper/oback-signing-backup/`（签名备份目录），可直接复用为 ModernQQ 的 `TM_KEYSTORE` 来源。

---

## 11. 模块设置界面（值得借鉴的写法）

### 11.1 三层架构

```
data/repository/SettingsRepository.kt      接口
data/repository/SettingsRepositoryImpl.kt  实现（SharedPreferences "settings"）
ui/screen/settings/SettingsScreen.kt      路由 → ViewModel → UiState → Actions → 两套 UI
ui/screen/settings/SettingsUiState.kt     @Immutable data class SettingsUiState (24 字段)
                                          @Immutable data class SettingsScreenActions(...)
ui/screen/settings/SettingsMaterial.kt    Material 3 Expressive 版
ui/screen/settings/SettingsMiuix.kt       Miuix 版
ui/screen/colorpalette/                   主题/调色页（移植 KernelSU ColorPalette, GPL-3.0）
```

### 11.2 设置键全表（`SettingsRepositoryImpl.kt`，prefs 名 `settings`）

```
ui_mode, color_mode, miuix_monet, key_color, color_style, color_spec,
enable_predictive_back, enable_swipe_dismiss, pager_interception_mode,
enable_blur, enable_floating_bottom_bar, enable_floating_bottom_bar_blur,
enable_launcher_floating_toolbar, enable_navigation_badge,
enable_double_tap_plus_one, show_chat_top_bar_avatar,
show_top_app_bar, top_app_bar_style, show_navigation_bar, navigation_bar_mode,
floating_navigation_bar_style, floating_navigation_bar_position,
nav_rail_expanded, page_scale
```
另有 `val UI_SETTINGS_KEYS = setOf(...)` 标记哪些键变化需要重建 UI。

### 11.3 设置页骨架（`SettingsScreen.kt`）

```kotlin
@Composable
fun SettingPager(navigator: NavNavigator) {
    val viewModel: SettingsViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = SettingsScreenActions(
        onOpenTheme = { navigator.push(Route.ColorPalette) },
        onSetUiModeIndex = { viewModel.setUiMode(uiModeFromIndex(it)) },
        onOpenAbout = { navigator.push(Route.About) },
        onSetDoubleTapPlusOne = { viewModel.setDoubleTapPlusOne(it) },
        onSetShowChatTopBarAvatar = { viewModel.setShowChatTopBarAvatar(it) },
    )
    when (LocalUiMode.current) {
        UiMode.Miuix   -> SettingPagerMiuix(uiState, actions)
        UiMode.Material -> SettingPagerMaterial(uiState, actions)
    }
}
```
**模式**：`ui/UiMode.kt` → `enum UiMode(val value: String) { Miuix("miuix"), Material("material") }`，`DEFAULT_VALUE = "miuix"`，通过 `staticCompositionLocalOf { UiMode.Miuix }` 下发。

### 11.4 M3E 设置页组件写法（`SettingsMaterial.kt`）

```kotlin
ExpressiveScaffold(
    topBar = {
        LargeFlexibleTopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = { TopBarBackButton(onClick = { navigator.pop() }) },
            colors = expressiveTopAppBarColors(),
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState()),
        )
    }
) { padding ->
    Column(
        Modifier.padding(padding).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SegmentedColumn {
            SegmentedDropdownItem(...)   // 图标 + 标题 + 摘要 + 箭头
            SegmentedListItem(...)       // 图标 + 标题 + 摘要
            SegmentedSwitchItem(...)     // 图标 + 标题 + 开关
        }
    }
}
```

### 11.5 跨进程设置读写（**这是 Xposed 模块最容易踩的坑**）

宿主进程与模块 App 是两个进程，标准 `SharedPreferences` 不通。Material3TIM 用三层回退（`HostSettingsPrefs.kt` + `MainModule.readHostBoolSetting`）：

```
读：① 直接读宿主私有目录 <dataDir>/shared_prefs/material3tim_host.xml（正则解析 <boolean name="k" value="true|false"/>）
    ② ActivityThread.currentApplication().getSharedPreferences("material3tim_host", MODE_PRIVATE)
    ③ getRemotePreferences("settings")（libxposed API 102 提供的跨进程偏好）
写：只写宿主本地副本 + notifyChanged（跨进程写回模块 App 尚未实现 → 这是它的已知缺口）
```
`ModuleContext.getSharedPreferences("settings")` 把宿主 Compose 里的 `R.string.*` / `SettingsRepository` 全部重定向到这层门面。

---

## 12. 最关键的 10 段代码（可直接复用）

### ① libxposed API 102 入口 —— `xposed/MainModule.kt`

```kotlin
package com.material3tim.xposed

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

class MainModule : XposedModule() {
    companion object {
        const val TAG = "Material3Tim"
        const val TARGET_PACKAGE = "com.tencent.tim"
        @Volatile var instance: MainModule? = null; private set
        @Volatile var hostClassLoader: ClassLoader? = null; private set
    }

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        instance = this
        Log.i(TAG, "onModuleLoaded process=${param.processName} systemServer=${param.isSystemServer}")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        Log.i(TAG, "onPackageReady ${param.packageName} first=${param.isFirstPackage}")
        hostClassLoader = param.classLoader
        try {
            val enabled = readHostBoolSetting(param.applicationInfo.dataDir, "enable_predictive_back", false)
            com.material3tim.M3TimApplication.setEnableOnBackInvokedCallback(param.applicationInfo, enabled)
        } catch (t: Throwable) { Log.w(TAG, "enableOnBackInvokedCallback failed", t) }
        try { TimUiHook.install(this, param.classLoader) }
        catch (t: Throwable) { Log.e(TAG, "install hooks failed", t) }
    }
}
```
**借鉴点**：`onPackageReady` 是 libxposed 102 的挂载点（不再是传统 `handleLoadPackage`）；`param.classLoader` 就是宿主 ClassLoader，反射全部基于它。

---

### ② 返回键 hook 的正确姿势 —— `xposed/TimUiHook.kt:95-111`

```kotlin
/**
 * TIM 的 `AppActivity.onBackPressed()` 重写后**不会调用 super**，所以 hook `Activity.onBackPressed`
 * 抓不到；必须直接 hook `mqq.app.AppActivity.onBackPressed`。
 */
private fun hookBackPressed(module: MainModule, classLoader: ClassLoader) {
    val hookTarget = runCatching {
        classLoader.loadClass("mqq.app.AppActivity").getDeclaredMethod("onBackPressed")
    }.getOrNull() ?: return
    module.hook(hookTarget).intercept { chain ->
        val activity = chain.thisObject as? Activity
        if (activity != null && activity.javaClass.name == MAIN_ACTIVITY && UiHost.consumeBack(activity)) {
            null                     // 吞掉：返回 null 表示不调用原方法
        } else {
            chain.proceed()
        }
    }
}
```
**借鉴点**：QQ 的 `AppActivity` 同样重写了 `onBackPressed`，这个坑 QQ 版一模一样。

---

### ③ Compose 覆盖层接管宿主 —— `xposed/UiHost.kt:389-412`

```kotlin
private fun attachToDecor(activity: Activity, view: ComposeView) {
    val decor = activity.window?.decorView as? ViewGroup ?: return
    if (view.parent === decor) return                       // 幂等
    if (view.parent is ViewGroup) (view.parent as ViewGroup).removeView(view)
    decor.addView(
        view,
        ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    Log.i(TAG, "compose overlay attached to decorView (${activity.javaClass.simpleName})")
}
```
**借鉴点**：**不清空 `setContentView` 的 content**，而是叠一层。否则宿主后续 `findViewById(...).addView(...)` 的强假设会 NPE。

---

### ④ 宿主内模块 Context 的致命坑 —— `xposed/ModuleContext.kt`（全文）

```kotlin
internal class ModuleContext(
    base: Context,
    private val moduleResources: Resources,
    private val settingsPrefs: SharedPreferences,
) : ContextWrapper(base) {

    override fun getResources(): Resources = moduleResources
    override fun getAssets(): AssetManager = moduleResources.assets

    /**
     * 注意：不能返回 `moduleResources.newTheme()` 这种空主题。空主题里
     * `magnifierWidth` / `magnifierHeight` / `magnifierZoom` 全是 0，长按文本输入框时
     * 系统文本选择放大镜（android.widget.Magnifier）会在 `performPixelCopy` 里执行
     * `Bitmap.createBitmap(0, 0)` → 直接崩溃（IllegalArgumentException: width and height must be > 0）。
     */
    @Suppress("DEPRECATION")
    private val hostTheme: Resources.Theme = moduleResources.newTheme().apply {
        applyStyle(android.R.style.Theme_DeviceDefault, true)   // 叠加系统默认属性（含 magnifierStyle）
    }

    override fun getTheme(): Resources.Theme = hostTheme

    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        if (name == SETTINGS_PREFS) settingsPrefs else super.getSharedPreferences(name, mode)

    private companion object { const val SETTINGS_PREFS = "settings" }
}
```
**借鉴点**：**这是本项目最值钱的一个坑**。做 QQ 版如果漏掉 `applyStyle(Theme_DeviceDefault, true)`，长按输入框必崩。

---

### ⑤ 模块 APK 资源加载（五级回退）—— `xposed/ModuleResources.kt`

```kotlin
fun createModuleResources(module: MainModule, activity: Activity): Resources? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    // 刚升级模块时 LSPosed 注入的 APK 路径可能短暂失效，重试几次直到拿到有效资源。
    repeat(4) { attempt ->
        var apkPath = runCatching { moduleApkPath(module, activity) }.getOrNull()
        if (apkPath == null) {
            // 覆盖安装后旧路径被删除：优先用同版本缓存副本（资源 id 一致）。
            apkPath = cachedApkForCurrentVersion(activity)
        }
        if (apkPath.isNullOrEmpty()) {
            Log.w(TAG, "module apk path not found (attempt $attempt)")
        } else {
            val res = try {
                val assetManager = android.content.res.AssetManager::class.java
                    .getDeclaredConstructor().newInstance()
                val added = android.content.res.AssetManager::class.java
                    .getDeclaredMethod("addAssetPath", String::class.java)
                    .invoke(assetManager, apkPath) as? Int ?: 0
                if (added == 0) null else {
                    val hostRes = activity.resources
                    @Suppress("DEPRECATION")
                    val candidate = Resources(assetManager, hostRes.displayMetrics, hostRes.configuration)
                    if (!markerOk(candidate)) null else candidate     // marker 校验
                }
            } catch (t: Throwable) { null }
            if (res != null) { cacheModuleApk(activity, apkPath); return res }
        }
        if (attempt < 3) android.os.SystemClock.sleep(150L)
    }
    return null
}
```
`moduleApkPath` 的五级回退链：
```
module.moduleApplicationInfo?.sourceDir
→ protectionDomain.codeSource.location.path
→ classLoader.getResource("AndroidManifest.xml") 正则 jar:file:(.*)!/
→ packageManager.getApplicationInfo("io.github.linx3141.material3tim", 0).sourceDir
→ /proc/self/maps 里找含 "material3tim" 的 .apk
```
**借鉴点**：模块覆盖安装后旧路径会失效，这是 LSPosed 模块的必答题。

---

### ⑥ 沉浸式窗口配置 + 宿主重置兜底 —— `xposed/UiHost.kt:414-434`

```kotlin
private fun configureWindow(activity: Activity) {
    applyImmersiveWindowFlags(activity)
    synchronized(immersiveHooked) { if (immersiveHooked[activity] == true) return; immersiveHooked[activity] = true }
    val decor = activity.window?.decorView ?: return
    try {
        decor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> reapplyImmersiveWindowFlags(activity) }
        decor.setOnApplyWindowInsetsListener { view, insets ->
            reapplyImmersiveWindowFlags(activity)
            view.onApplyWindowInsets(insets)
        }
    } catch (t: Throwable) { Log.w(TAG, "attach immersive listeners failed: ${t.message}") }
}
```
`applyImmersiveWindowFlags` 做：`WindowCompat.setDecorFitsSystemWindows(window,false)`、`statusBarColor/navigationBarColor = TRANSPARENT`、`isNavigationBarContrastEnforced=false`(Q+)、`layoutInDisplayCutoutMode=SHORT_EDGES`(P+)、`softInputMode = SOFT_INPUT_ADJUST_NOTHING`。
**借鉴点**：QQ 会自己重置窗口配置导致沉浸失效，必须挂 layout/insets 监听反复重设。

---

### ⑦ 主题与动态取色 —— `ui/theme/MaterialTheme.kt`（全文）

```kotlin
@Composable
fun MaterialM3TimTheme(appSettings: AppSettings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val monetContext = LocalMonetContext.current ?: context
    val systemDarkTheme = isSystemInDarkTheme()
    val darkTheme = appSettings.colorMode.isDark || (appSettings.colorMode.isSystem && systemDarkTheme)
    val amoledMode = appSettings.colorMode.isAmoled
    val dynamicColor = appSettings.keyColor == 0          // 0 = 跟随系统莫奈

    val colorScheme = rememberM3TimColorScheme(
        seedColor = if (dynamicColor) Color.Unspecified else Color(appSettings.keyColor),
        isDark = darkTheme, isAmoled = amoledMode,
        paletteStyle = appSettings.paletteStyle, colorSpec = appSettings.colorSpec,
    )

    LaunchedEffect(darkTheme) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val animatedColorScheme = colorScheme.animateAsState()   // 切换主题带动画

    MaterialExpressiveTheme(
        colorScheme = animatedColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = { content() },
    )
}
```

---

### ⑧ MaterialKolor 6.0 适配层 —— `ui/theme/DynamicColorSchemeCompat.kt`（全文）

```kotlin
@Composable
fun rememberM3TimDynamicColorScheme(
    seedColor: Color, isDark: Boolean, style: PaletteStyle, specVersion: ColorSpecVersion,
): ColorScheme = rememberDynamicColorScheme(
    seedColor = seedColor, isDark = isDark, isAmoled = false,
    style = style.toMaterialKolorStyle(), specVersion = specVersion.toMaterialKolorSpec(),
)

internal fun PaletteStyle.toMaterialKolorStyle(): MaterialKolorPaletteStyle = when (this) {
    PaletteStyle.TonalSpot   -> MaterialKolorPaletteStyle.TonalSpot
    PaletteStyle.Neutral     -> MaterialKolorPaletteStyle.Neutral
    PaletteStyle.Vibrant     -> MaterialKolorPaletteStyle.Vibrant
    PaletteStyle.Expressive  -> MaterialKolorPaletteStyle.Expressive
    PaletteStyle.Rainbow     -> MaterialKolorPaletteStyle.Rainbow
    PaletteStyle.FruitSalad  -> MaterialKolorPaletteStyle.FruitSalad
    PaletteStyle.Monochrome  -> MaterialKolorPaletteStyle.Monochrome
    PaletteStyle.Fidelity    -> MaterialKolorPaletteStyle.Fidelity
    PaletteStyle.Content     -> MaterialKolorPaletteStyle.Content
    PaletteStyle.Cmf         -> MaterialKolorPaletteStyle.Cmf()   // CMF 是 class，可带第二种子色
}

internal fun ColorSpecVersion.toMaterialKolorSpec(): ColorSpec.SpecVersion = when (this) {
    ColorSpecVersion.SPEC_2021 -> ColorSpec.SpecVersion.SPEC_2021
    ColorSpecVersion.SPEC_2025 -> ColorSpec.SpecVersion.SPEC_2025
    ColorSpecVersion.SPEC_2026 -> ColorSpec.SpecVersion.SPEC_2026
}
```
**借鉴点**：`material-kolor` 6.0.0 与 `miuix` 0.9.5 依赖的 `material-color-utilities` 版本必须统一为 6.0.0，否则 `NoClassDefFoundError`（README 明确记了这个坑）。

---

### ⑨ 气泡圆角 —— `ui/screen/chat/ChatBubbleGrouping.kt:111-143`

```kotlin
/**
 * 分组感知的气泡圆角。
 * - 单条消息：四角都是胶囊大圆角（24dp）；
 * - 同一发送者的连续消息：只在**贴近头像/屏幕对齐边的那一侧**、且**与相邻气泡相接的角**收成小圆角（6dp），
 *   另一侧（气泡长度参差的一侧）始终保持胶囊大圆角。
 */
internal fun chatBubbleShape(position: ChatBubblePosition, isMe: Boolean): RoundedCornerShape {
    if (position == ChatBubblePosition.Single) return RoundedCornerShape(ChatBubbleCornerLarge)
    val large = ChatBubbleCornerLarge
    val small = ChatBubbleCornerSmall
    val topJunction = position == ChatBubblePosition.Middle || position == ChatBubblePosition.Last
    val bottomJunction = position == ChatBubblePosition.First || position == ChatBubblePosition.Middle
    return if (isMe) {
        RoundedCornerShape(topStart = large, topEnd = if (topJunction) small else large,
                           bottomEnd = if (bottomJunction) small else large, bottomStart = large)
    } else {
        RoundedCornerShape(topStart = if (topJunction) small else large, topEnd = large,
                           bottomEnd = large, bottomStart = if (bottomJunction) small else large)
    }
}

internal val ChatBubbleCornerLarge = 24.dp
internal val ChatBubbleCornerSmall = 6.dp
/** Miuix 风格：气泡始终是胶囊形（四角 24dp），不做 M3 Expressive 的分段小圆角。 */
internal val ChatMiuixBubbleShape: RoundedCornerShape = RoundedCornerShape(ChatBubbleCornerLarge)
```

---

### ⑩ QQNT kernel 反射桥（数据层）—— `xposed/TimBridge.kt`

```kotlin
private fun initKernel(): Boolean {
    if (kernelService != null) return true
    return try {
        val cl = hostClassLoader() ?: return false
        val mobileQQClass = Class.forName("mqq.app.MobileQQ", false, cl)
        val mobileQQ = mobileQQClass.getField("sMobileQQ").get(null) ?: return false
        val runtime = mobileQQClass.getMethod("peekAppRuntime").invoke(mobileQQ) ?: return false
        appRuntime = runtime
        val kernelClass = Class.forName("com.tencent.qqnt.kernel.api.IKernelService", false, cl)
        val kernel = runtime.javaClass
            .getMethod("getRuntimeService", Class::class.java, String::class.java)
            .invoke(runtime, kernelClass, "") ?: return false
        kernelService = kernel
        avatarSizeClass = runCatching {
            Class.forName("com.tencent.qqnt.kernel.nativeinterface.AvatarSize", false, cl)
        }.getOrNull()
        avatarSizeClass?.enumConstants?.forEach { constant ->
            val name = (constant as? Enum<*>)?.name
            if (name == "SMALL") avatarSizeSmall = constant
            if (name == "BIG") avatarSizeBig = constant
        }
        Log.i(TAG, "TimBridge kernel ready: ${kernel.javaClass.simpleName}"); true
    } catch (t: Throwable) {
        Log.e(TAG, "TimBridge kernel init failed: ${t.javaClass.simpleName} ${t.message}", t); false
    }
}
```
文件头注释（**方法论核心**）：
```
mqq.app.MobileQQ.sMobileQQ.peekAppRuntime()
    .getRuntimeService(IKernelService::class.java, "")
    ├─ getRecentContactService()  → 最近会话列表（同步 a(): List<RecentContactInfo>）
    ├─ getMsgService()            → 会话消息（getAioFirstViewLatestMsgs）+ 发消息（sendMsg）
    ├─ getBuddyService()          → 好友列表 / 联系人详情
    └─ IKernelMsgListener         → 消息推送 / 媒体下载完成等回调
```
> 「TIM 的接口类名/方法名被混淆（如 `com.tencent.qqnt.kernel.api.x.a()`），**全部用反射按『方法形状』查找**，只依赖 `kernel.nativeinterface` 里未混淆的 native 数据类 getter。」

---

## 13. README 记录的工程教训（直接抄进 ModernQQ 的开发规范）

1. **长按输入框崩溃** = ModuleContext 空主题导致 `Magnifier` 尺寸为 0 → 叠加 `Theme.DeviceDefault` 修复（见代码 ④）。
2. **Compose 1.13 + material3 pin 旧 alpha** → 首页滑动 janky ~13% → 改用 **BOM 管理 material3** 后降到 ~3.4%（p90 15ms）。**不要手写 material3 版本号。**
3. **materialkolor 5.0.1 与 miuix 0.9.5 的 `material-color-utilities` 5/6 冲突** → `NoClassDefFoundError` → 统一到 utilities **6.0.0**。
4. **模块 APK 覆盖安装后路径失效** → 四级回退 + 缓存副本 + 自动重启宿主（90 秒防循环）。
5. **从后台回前台必须把 Compose lifecycle 恢复 `RESUMED`**，否则 `WindowRecomposer` 帧时钟暂停 —— 现象是「点击能收到但界面不重组、fling 无惯性」。
6. **QQ/TIM 的 `QBaseActivity` 用 `JefsClass.checkAndDoSync` 做「离开 TIM」二次确认** → 自己发起的文件/拍照选择必须放行（见代码 ② 的 hook 8）。

---

## 14. 给 ModernQQ（QQ 版）的落地建议

### 14.1 可以 1:1 复用（改包名/常量即可）

| 项 | 做法 |
|---|---|
| libxposed 入口 | 抄 `MainModule.kt`，`TARGET_PACKAGE = "com.tencent.mobileqq"`，`scope.list` 改 `com.tencent.mobileqq` |
| `module.prop` | `minApiVersion=101` / `targetApiVersion=102` / `staticScope=true`（与我们的 API 102 完全一致） |
| 覆盖层接管 | 抄 `UiHost.attachToDecor` + `configureWindow` |
| ModuleContext 主题坑 | **必抄** `applyStyle(android.R.style.Theme_DeviceDefault, true)` |
| 模块 APK 路径回退 | 抄 `ModuleResources.moduleApkPath` 五级链 |
| 返回键 hook | 抄 `mqq.app.AppActivity.onBackPressed`（QQ 同名） |
| 主 Activity 常量 | `com.tencent.mobileqq.activity.SplashActivity` —— **TIM 与 QQ 同名** |
| 沉浸式窗口 | 抄 `applyImmersiveWindowFlags` + layout/insets 反复重设 |
| 主题引擎 | 抄 `MaterialTheme.kt` + `DynamicColorSchemeCompat.kt` + `Theme.kt` 的枚举体系 |
| 气泡圆角算法 | 抄 `chatBubbleShape` |
| 设置页骨架 | 抄 `SettingsScreen.kt` 的 ViewModel → UiState → Actions → 双风格分派 |

### 14.2 必须重写/重新探测

| 项 | 原因 |
|---|---|
| `TimBridge`（22601 行） | QQ 的 NT kernel 接口与 TIM **版本不同、方法名混淆不同**，必须按 QQ 实际版本重新做「方法形状」探测。**这是 ModernQQ 的最大工作量** |
| `scope.list` / `TARGET_PACKAGE` | `com.tencent.tim` → `com.tencent.mobileqq` |
| 版本适配 | **没有现成表可抄**，需要自己建「QQ 版本 → 可用 API 能力」探测矩阵（Material3TIM 的教训：TIM 4.1.0 的群文件 API 直接 `api_fun Not Found`） |
| 群文件 / 红包 / 已读回执 | README 明确这些在 TIM 上都还没完成，QQ 侧更早 |

### 14.3 路线选择建议

Material3TIM 的「全量 Compose 替换」适合**高投入、长周期**项目。若 ModernQQ 目标只是「Material 3 风格美化」，建议**分两阶段**：

- **阶段 A（快速见效）**：只做**宿主资源换肤 + 系统栏/圆角/图标/气泡形状**的轻量 hook，targetSdk 对齐、风险小；
- **阶段 B（可选）**：再上 Compose 覆盖层，但**只接管主框架页**（SplashActivity），子页面保持原生。

**许可证提示**：Material3TIM 是 GPL-3.0，KernelSU Manager 的 ColorPalette 也是 GPL-3.0。**直接复制其源码会让 ModernQQ 变成 GPL-3.0**。若 ModernQQ 要闭源或 MIT/Apache，**只能借鉴思路、不能逐字复制**（尤其是 `ui/screen/colorpalette/` 整个目录直接来自 KernelSU）。

---

## 附录 A：本地落地物

| 路径 | 说明 |
|---|---|
| `/home/haper/Documents/deepseek-harness/ModernQQ/Material3TIM/` | 参考仓库完整克隆（git 仓库，可 `git log` / `git tag`） |
| `/home/haper/Documents/deepseek-harness/ModernQQ/Material3TIM_技术报告.md` | 本报告 |

## 附录 B：关键文件索引

| 用途 | 路径 |
|---|---|
| 模块入口 | `Material3TIM/app/src/main/java/com/material3tim/xposed/MainModule.kt` |
| 全部 hook | `Material3TIM/app/src/main/java/com/material3tim/xposed/TimUiHook.kt` |
| 覆盖层接管 | `Material3TIM/app/src/main/java/com/material3tim/xposed/UiHost.kt` |
| 宿主 Context | `Material3TIM/app/src/main/java/com/material3tim/xposed/ModuleContext.kt` |
| 资源加载 | `Material3TIM/app/src/main/java/com/material3tim/xposed/ModuleResources.kt` |
| 设置门面 | `Material3TIM/app/src/main/java/com/material3tim/xposed/HostSettingsPrefs.kt` |
| 宿主 Owner 补全 | `Material3TIM/app/src/main/java/com/material3tim/xposed/HostOwners.kt` |
| QQNT 数据桥 | `Material3TIM/app/src/main/java/com/material3tim/xposed/TimBridge.kt` |
| 主题引擎 | `Material3TIM/app/src/main/java/com/material3tim/ui/theme/` |
| 气泡圆角 | `Material3TIM/app/src/main/java/com/material3tim/ui/screen/chat/ChatBubbleGrouping.kt` |
| 设置页 | `Material3TIM/app/src/main/java/com/material3tim/ui/screen/settings/` |
| 主题设置页 | `Material3TIM/app/src/main/java/com/material3tim/ui/screen/colorpalette/` |
| 模块元数据 | `Material3TIM/app/src/main/resources/META-INF/xposed/` |
| 版本目录 | `Material3TIM/gradle/libs.versions.toml` |
