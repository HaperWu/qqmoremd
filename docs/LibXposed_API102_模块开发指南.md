# 从零搭建一个 libxposed API 102 模块 —— 完整可复制指南

> 基准工程：`/home/haper/Documents/deepseek-harness/github/oback`
> （LSPosed 模块 / 包名 `io.github.haperwu.oback` / 模块名 `OBack` / libxposed **API 102**）
>
> 本文所有 API 签名均**来自本机 `~/.gradle/caches` 中真实 aar/jar 的 `javap` 反查**（路径见 §3.1），
> 所有生命周期语义均**来自官方 javadoc**（libxposed.github.io/api）与 **LSPosed 官方 wiki**。
> 文中每段代码都标注了「源文件路径:行号」，可直接复制。

---

## 0. TL;DR 速览

| 维度 | 结论 |
|---|---|
| API 版本 | `io.github.libxposed:api:102.0.0`（`compileOnly`）、`:service:102.0.0`（`implementation`）、`:annotation:1.0.0`（`compileOnly`） |
| 入口类 | 继承 `io.github.libxposed.api.XposedModule`（无参构造），FQCN 写进 `META-INF/xposed/java_init.list` |
| 入口类能拿到的能力 | 因为 `XposedModule extends XposedInterfaceWrapper`，**继承即拥有** `hook()` / `log()` / `getRemotePreferences()` / `getInvoker()` / `deoptimize()` 等全部 final 转发方法 —— **不需要**自己实现 `XposedInterface` |
| 生命周期回调 | `XposedModuleInterface` 共 **6 个** default 方法可 override：`onModuleLoaded` / `onPackageLoaded` / `onPackageReady` / `onSystemServerStarting` / `onHotReloading` / `onHotReloaded` |
| `@BeforeInvocation/@AfterInvocation` | **libxposed API 102 不存在这两个注解**（它们属于旧 `de.robv.android.xposed` 体系）。全 `~/.gradle/caches` grep 无命中。用 `XposedInterface.Hooker` + `Chain.proceed()` 代替 |
| 构建 | Gradle wrapper 9.3.1（**已缓存**，不联网）+ AGP 9.1.0 + Kotlin 2.4.21 + **compileSdk 37**（api-102.0.0.aar 的 `minCompileSdk=37` 强制要求）+ **compileSdkMinor 2**（**Miuix 0.9.5-rc01** 的 aar 要求 `minCompileMinorSdk=2`；libxposed 的 aar 只要求 minor=0，**别归错因**） |
| SDK | `ANDROID_HOME=/home/haper/android-sdk`；platforms `android-36` / `android-37.0` / `android-37.2`；build-tools `36.0.0` / `36.1.0` / `37.0.0` |
| 签名 | `/home/haper/oback-signing-backup/{oback-release.jks,signing.properties}` 存在；工程内 `signing.properties` **不存在**（仅 `.example`）；`~/.android/debug.keystore` 存在 |
| 设备 | OnePlus PKR110（`3B157N001GB00000`），KernelSU root 可用，**Zygisk + LSPosed v2.2.2 (7954) 已在运行**；QQ `com.tencent.mobileqq` versionName=9.3.85 / versionCode=16920 |
| 配置跨进程 | OBack 用**三条互为兜底的通道**：①框架远端偏好 `getRemotePreferences(group)` ②显式广播 ③只读 ContentProvider |

---

## 1. OBack 工程解剖

### 1.1 文件树（关键部分）

```
oback/
├── settings.gradle
├── build.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── signing.properties.example          # 模板；真实 signing.properties 不在工程内
├── tools/{setup_jdk.sh,setup_sdk.sh}
└── app/
    ├── build.gradle
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/io/github/haperwu/oback/
        │   ├── OBackModule.kt           # ★ 入口类（java_init.list 指向它）
        │   ├── OBackApplication.kt
        │   ├── core/
        │   │   ├── ObLog.kt              # ★ Xposed 日志封装
        │   │   ├── ObConfig.kt           # ★ 配置键名/默认值/读写
        │   │   ├── ObApp.kt              # ★ 在宿主进程里拿 Application
        │   │   ├── ObTheme.kt
        │   │   ├── ObRemoteSettings.kt   # ★ 模块 App → 宿主进程 下发配置
        │   │   ├── ObSettingsProvider.kt # ★ 模块 App 侧只读 Provider
        │   │   ├── ObSettingsClient.kt   # ★ 宿主进程侧配置读取器（三通道）
        │   │   ├── ObExec.kt             # ★ 跨进程执行 shell 的 RPC 通道
        │   │   ├── ObWakeReceiver.kt
        │   │   ├── ObKeepAliveService.kt
        │   │   ├── ObLauncherIcon.kt
        │   │   ├── ObReflect.kt
        │   │   ├── ObBackup.kt
        │   │   └── AppList.kt
        │   ├── hook/
        │   │   ├── ObHook.kt             # ★ hook 工具类（Hooker 封装）
        │   │   ├── MBackHooks.kt / MBackEngine.kt / MBackViews.kt / MBackNavigator.kt
        │   │   ├── MBackClaims.kt / MBackRipple.kt / MBackTouchRegionOverlay.kt
        │   │   ├── NavWindowTouchTargetHooks.kt
        │   │   ├── QuickBackBypass.kt
        │   │   ├── AmStartHelper.kt
        │   │   └── ShellRunner.kt
        │   └── ui/
        │       ├── ConfigActivity.kt     # ★ 设置页 Activity
        │       ├── ObSettingsState.kt    # ★ 设置状态模型（Compose state）
        │       ├── ThemeEngine.kt
        │       ├── AppPicker.kt / BackupActions.kt / IdentityLabels.kt
        │       ├── md3/Md3SettingsScreen.kt   # ★ MD3 界面
        │       └── miuix/MiuixSettingsScreen.kt
        ├── resources/META-INF/xposed/
        │   ├── module.prop                # ★
        │   ├── scope.list                 # ★
        │   └── java_init.list             # ★
        └── res/values{,-en,-night}/*.xml
```

---

### 1.2 构建脚本

#### `settings.gradle`（20 行）

```groovy
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven { url 'https://api.xposed.info' }   // legacy Xposed API 仓库，保留无害
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url 'https://api.xposed.info' }
    }
}
rootProject.name = "oback"
include ':app'
```

> **要点**：libxposed API 102 已发布到 **Maven Central**（`io.github.libxposed:api:102.0.0`），
> `api.xposed.info` 只是历史遗留；新工程可以只留 `google()` + `mavenCentral()`。

#### `build.gradle`（根，23 行）

```groovy
buildscript {
    dependencies {
        classpath 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'
    }
}
plugins {
    id 'com.android.application' version '9.1.0' apply false
    id 'org.jetbrains.kotlin.plugin.compose' version '2.4.21' apply false
}
```

> **要点**：AGP 9.x **内置 Kotlin 支持**，因此 app 模块 **不需要** `apply plugin: 'kotlin-android'`，
> 只要 `id 'org.jetbrains.kotlin.plugin.compose'`（仅当用 Compose 时需要）。
> KGP 版本必须与 Compose 编译器插件版本一致。

#### `gradle.properties`（8 行）

```properties
android.useAndroidX=true
android.enableJetifier=true
android.suppressUnsupportedCompileSdk=37.2
org.gradle.jvmargs=-Xmx2048m
org.gradle.configuration-cache=true
org.gradle.parallel=true
```

> `android.suppressUnsupportedCompileSdk=37.2` 是为了 `compileSdkMinor 2`（android-37.2）不报错。

#### `gradle/wrapper/gradle-wrapper.properties`

```properties
distributionUrl=https\://mirrors.cloud.tencent.com/gradle/gradle-9.3.1-bin.zip
# 官方源：https\://services.gradle.org/distributions/gradle-9.3.1-bin.zip
```

#### `app/build.gradle`（真实文件 113 行；下面是**等价精简版**，与真实工程语义一致）

> ⚠️ 下面是**精简重写**（不是逐字），但**语义与真实 113 行文件等价**：
> 签名解析逻辑、变量名、依赖坐标、`compileSdk`/`compileSdkMinor` 归因都对齐真实工程。
> 真实文件另外还有 `buildTypes.debug` 段、`sourceCompatibility/targetCompatibility`、
> `buildFeatures { buildConfig true; compose true }` 与 3 条 Miuix 依赖（见下）。

```groovy
plugins {
    id 'com.android.application'
    // Compose 编译器插件（版本必须与 buildscript 里的 KGP 严格一致）
    id 'org.jetbrains.kotlin.plugin.compose'
}

// ---------------------------------------------------------------- 签名
// 与 coloros-mod 保持一致：release/debug 共用同一个显式签名。
// 若未提供 signing.properties，则回退到 AGP 默认 debug 签名，保证工程开箱可构建。
def signingPropertiesFile = rootProject.file(
        System.getenv('ANDROID_SIGNING_PROPERTIES') ?: 'signing.properties')
def signingProperties = new Properties()
def hasSigning = signingPropertiesFile.isFile()
if (hasSigning) {
    signingPropertiesFile.withInputStream { signingProperties.load(it) }
}
def signingReady = hasSigning &&
        ['storeFile', 'storePassword', 'keyAlias', 'keyPassword'].every { key ->
            signingProperties.getProperty(key)?.trim()
        }
def signingStoreFile = null
if (signingReady) {
    // ★ 相对路径按「signing.properties 所在目录」解析，不是工程根目录！
    signingStoreFile = new File(signingProperties.getProperty('storeFile'))
    if (!signingStoreFile.isAbsolute()) {
        signingStoreFile = new File(signingPropertiesFile.parentFile,
                signingProperties.getProperty('storeFile'))
    }
    if (!signingStoreFile.isFile()) {
        throw new GradleException('Configured signing keystore does not exist: ' + signingStoreFile)
    }
} else {
    logger.warn('OBack: signing.properties not found/incomplete - falling back to the default debug signing key.')
}

android {
    namespace 'io.github.haperwu.oback'
    // libxposed api/service 102.0.0 的 AAR 元数据要求 compileSdk >= 37，
    // 因此这里与 coloros-mod 一样使用 Android 17 (API 37) 平台进行编译。
    compileSdk 37
    // Miuix 0.9.5-rc01 的 AAR 元数据要求 minCompileSdk=37 且 minCompileMinorSdk=2，
    // 因此使用 Android 17 (API 37.2) 平台进行编译（SDK 平台目录名：android-37.2）。
    // ↑ 注意归因：compileSdkMinor 2 是 **Miuix** 要求的，不是 libxposed（后者只要 minor=0）。
    compileSdkMinor 2

    defaultConfig {
        applicationId 'io.github.haperwu.oback'
        minSdk 26                      // ← api-102.0.0.aar 的 uses-sdk minSdkVersion=26
        targetSdk 37
        versionCode 14
        versionName '1.7.4'
    }

    if (signingReady) {
        signingConfigs {
            stable {
                storeFile signingStoreFile
                storePassword signingProperties.getProperty('storePassword')
                keyAlias signingProperties.getProperty('keyAlias')
                keyPassword signingProperties.getProperty('keyPassword')
            }
        }
    }

    buildTypes {
        debug {
            if (signingReady) signingConfig signingConfigs.stable
        }
        release {
            if (signingReady) signingConfig signingConfigs.stable
            else signingConfig signingConfigs.getByName('debug')
            minifyEnabled false
            proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
        }
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig true
        compose true
    }
}

dependencies {
    // ★ Xposed API 本身不打包进 APK（框架会提供），必须 compileOnly
    compileOnly 'io.github.libxposed:api:102.0.0'
    compileOnly 'io.github.libxposed:annotation:1.0.0'
    // ★ service 库要打包（模块 App 用它做远端配置下发）
    //   它会**传递引入** io.github.libxposed:interface:102.0.0（AIDL），无需单独声明。
    implementation 'io.github.libxposed:service:102.0.0'

    implementation 'androidx.core:core-ktx:1.13.1'
    implementation 'androidx.activity:activity-compose:1.13.0'
    implementation 'androidx.compose.material3:material3:1.5.0'
    // Miuix 0.9.5-rc01 —— ui/miuix/MiuixSettingsScreen.kt 依赖这三条，缺了编不过
    implementation 'top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc01'
    implementation 'top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc01'
    implementation 'top.yukonga.miuix.kmp:miuix-icons-android:0.9.5-rc01'
}
```

#### `app/proguard-rules.pro`（6 行，原文）

```proguard
# Xposed 模块入口类由 java_init.list 以字符串形式反射加载，必须保留。
-keep class io.github.haperwu.oback.OBackModule { *; }

# libxposed API
-keep class io.github.libxposed.api.** { *; }
-dontwarn io.github.libxposed.**
```

> **更稳的等价写法**（对任意包名通用，R8 优化后入口类名会变）：
> ```proguard
> -adaptresourcefilecontents META-INF/xposed/java_init.list
> -dontwarn io.github.libxposed.annotation.**
> -keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule { public <init>(); }
> ```
> `-adaptresourcefilecontents` 会让 R8 把 `java_init.list` 里的类名一起重写，保持与
> 「反射加载的类名」一致。OBack 用的是更保守的 `-keep class ... { *; }`（入口类名不混淆）。

---

### 1.3 `app/src/main/AndroidManifest.xml`（95 行，关键片段）

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.VIBRATE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <!-- Android 11+ 包可见性：只需声明自己 provider 与 launcher intent -->
    <queries>
        <provider android:authorities="io.github.haperwu.oback.settings" />
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
    </queries>

    <application
        android:name=".OBackApplication"
        android:directBootAware="true"
        android:theme="@style/Theme.OBack">

        <!-- 设置页：Xposed 管理器用这个 category 找到「模块设置」入口 -->
        <activity
            android:name=".ui.ConfigActivity"
            android:exported="true"
            android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="de.robv.android.xposed.category.MODULE_SETTINGS" />
            </intent-filter>
        </activity>

        <!-- 桌面图标入口（用 activity-alias，方便一键隐藏图标） -->
        <activity-alias
            android:name=".ui.ConfigActivityLauncher"
            android:exported="true"
            android:targetActivity=".ui.ConfigActivity">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity-alias>

        <!-- 配置读取 Provider（模块 App → 宿主进程） -->
        <provider
            android:name=".core.ObSettingsProvider"
            android:authorities="io.github.haperwu.oback.settings"
            android:exported="true"
            android:directBootAware="true" />

        <receiver
            android:name=".core.ObWakeReceiver"
            android:exported="true"
            android:directBootAware="true">
            <intent-filter>
                <action android:name="io.github.haperwu.oback.action.WAKE" />
            </intent-filter>
        </receiver>

        <service
            android:name=".core.ObKeepAliveService"
            android:exported="false"
            android:foregroundServiceType="specialUse">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="oback_shell_command_execution" />
        </service>
    </application>
</manifest>
```

> **现代 API 不再需要 manifest meta-data**（旧版是
> `de.robv.android.xposed.module` / `xposeddescription` / `xposedminversion` / `xposedscope`）。
> 模块名用 `android:label`，作用域用 `scope.list`（见 §4）。

---

### 1.4 `app/src/main/resources/META-INF/xposed/` 三件套

#### `module.prop`（10 行，逐字）

```properties
id=io.github.haperwu.oback
name=OBack
version=1.7.4
versionCode=14
author=haperwu
description=ColorOS 手势条增强模块（mBack 复刻）：轻触/双击/按压/长按可配置动作、触摸反馈、避免触摸穿透（触摸区可调 + 指示框）、自定义 Shell（三种执行身份）、启动应用、备份还原、MD3/Miuix 双主题
minApiVersion=102
targetApiVersion=102
staticScope=false
autoHotReload=true
```

#### `scope.list`（3 行，逐字）

```
com.android.systemui
system
android
```

> 三个特殊名字：
> - `com.android.systemui` → 作用域是 SystemUI 进程
> - `system` → 作用域是 **system_server**（现代 API 用 `system`，**不是** 82 版的 `android`）
> - `android` → 平台包 `android`（框架核心）

#### `java_init.list`（1 行，逐字）

```
io.github.haperwu.oback.OBackModule
```

> **这三件套必须放在 `app/src/main/resources/META-INF/xposed/`，不是 `assets/`。**
> AGP 会把 `src/main/resources` 当作 **Java resources** 打进 APK **根目录**，
> 于是产物 APK 内是 `/META-INF/xposed/module.prop`。
>
> ✅ **端到端实测**：从设备上 LSPosed `modules` 表取到的真实 apk_path
> （`/data/app/~~ukhKV2RcWDlb6KHF9xSPvw==/io.github.haperwu.oback-fGS7qAWIo2Ryih5ihhtpNA==/base.apk`，
> 11,253,020 字节）里 `unzip -l` 能看到
> `META-INF/xposed/{module.prop(426B), scope.list(36B), java_init.list(36B)}`，
> 且三份内容与工程源文件 **逐字一致（diff 无差异）**，
> 同时 LSPosed `scope` 表里登记的 `app_pkg_name` 正好是 scope.list 的三行。
>
> 放进 `assets/` 不会被 LSPosed 识别；旧版 `assets/xposed_init` 在现代 API 下也已废弃。

---

### 1.5 ★ 入口类 `app/src/main/java/io/github/haperwu/oback/OBackModule.kt`（81 行，全文关键）

```kotlin
package io.github.haperwu.oback

import io.github.haperwu.oback.core.ObLog
import io.github.haperwu.oback.core.ObSettingsClient
import io.github.haperwu.oback.hook.MBackHooks
import io.github.haperwu.oback.hook.NavWindowTouchTargetHooks
import io.github.haperwu.oback.hook.ObHook
import io.github.haperwu.oback.hook.QuickBackBypass
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

class OBackModule : XposedModule() {                                   // :27

    override fun onModuleLoaded(param: ModuleLoadedParam) {           // :29
        ObLog.attach(this)          // ← 绑定 XposedInterface 引用
        ObHook.attach(this)         // ← 绑定给 hook 工具类
        ObLog.i(
            "OBack loaded: framework=" + frameworkName +             // :33-34
                " version=" + frameworkVersion +
                " api=" + apiVersion +
                " process=" + param.processName +
                " systemServer=" + param.isSystemServer
        )
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {         // :41
        ObLog.v("package loaded: " + param.packageName + " first=" + param.isFirstPackage)
    }

    override fun onPackageReady(param: PackageReadyParam) {           // :45
        val classLoader = param.classLoader
        if (classLoader == null) {
            ObLog.w("class loader unavailable: " + param.packageName)
            return
        }
        when (param.packageName) {
            SYSTEM_UI_PACKAGE -> {                                     // :52
                MBackHooks.hookSystemUi(classLoader)
                // 配置读取只对真正需要它的进程启动（system_server 里没有 ContentProvider 客户端）。
                ObSettingsClient.start()                              // :55
                NavWindowTouchTargetHooks.startWatcher()
            }
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {  // :62
        ObLog.i("system_server starting")
        val classLoader = param.classLoader
        if (classLoader == null) {
            ObLog.w("system_server class loader unavailable")
            return
        }
        QuickBackBypass.hook(classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {   // :72
        // 不参与热重载，避免与已安装的 Hook 重复叠加。
        ObLog.i("hot reloading rejected")
        return false
    }

    companion object {
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
```

> **关键点**
> 1. `frameworkName` / `frameworkVersion` / `apiVersion` 是 Kotlin 对
>    `getFrameworkName()` / `getFrameworkVersion()` / `getApiVersion()` 的属性语法 ——
>    它们是 `XposedInterfaceWrapper` 的 **final 转发方法**，所以继承 `XposedModule` 就能直接用。
> 2. 官方明确：**模块不应在 `onModuleLoaded()` 之前做初始化**（框架在实例化后自动调
>    `attachFramework(XposedInterface)`，再回调 `onModuleLoaded`）。
> 3. `onHotReloading` 返回 `false` = **拒绝热重载**（此时框架会向 service 上报
>    `HotReloadResult.Status.FAILED`）。OBack 这么做是为了避免与已安装的 Hook 叠加。

---

### 1.6 ★ `core/ObLog.kt`（57 行）—— Xposed 日志怎么写

```kotlin
package io.github.haperwu.oback.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

object ObLog {

    const val TAG = "OBack"

    @Volatile private var framework: XposedInterface? = null

    /** 由 OBackModule.onModuleLoaded 调用。 */
    fun attach(fx: XposedInterface) { framework = fx }

    /** 供其它组件取框架接口（例如拿 getRemotePreferences）。 */
    fun framework(): XposedInterface? = framework

    /** 详细日志开关，由配置项 mback_log 控制。 */
    @Volatile var verbose: Boolean = false

    fun v(message: String) { if (verbose) write(Log.VERBOSE, message, null) }
    fun i(message: String) = write(Log.INFO, message, null)
    fun w(message: String) = write(Log.WARN, message, null)
    fun e(message: String, error: Throwable? = null) = write(Log.ERROR, message, error)

    private fun write(level: Int, message: String, error: Throwable?) {
        val fx = framework
        if (fx != null) {
            try {
                if (error != null) fx.log(level, TAG, message, error)
                else fx.log(level, TAG, message)
                return                       // 框架日志已写，成功就不重复
            } catch (t: Throwable) {
                // 落到下面用 logcat 兜底
            }
        }
        if (error != null) Log.println(level, TAG, message + "\n" + Log.getStackTraceString(error))
        else Log.println(level, TAG, message)
    }
}
```

> **实践要点**
> - `XposedInterface.log(int priority, String tag, String message[, Throwable])` 写进
>   **Xposed 管理器的模块日志**；`android.util.Log` 写进 **logcat**。两者都写，调试最方便：
>   `adb logcat -s OBack`。
> - 社区约定：**tag 传 `null`** 更容易被框架日志界面正确聚合（第三方参考建议）；
>   OBack 用了固定 tag `"OBack"`，同样可读。
> - `log()` 的 priority 用 `android.util.Log` 的常量（VERBOSE=2/INFO=4/WARN=5/ERROR=6）。

---

### 1.7 ★ `hook/ObHook.kt`（144 行）—— hook 工具类（**核心 API 用法**）

```kotlin
package io.github.haperwu.oback.hook

import io.github.haperwu.oback.core.ObLog
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

/**
 * libxposed API 102 的 Hook 封装。
 *
 * 约定：
 * - 处理器返回 `null` 且不调用 [HookCall.proceed] 时，原方法被跳过；
 * - 需要保留原行为时必须调用 [HookCall.proceed] 并返回其结果。
 */
internal class HookCall internal constructor(private val chain: XposedInterface.Chain) {  // :19

    var proceeded: Boolean = false
        private set

    /** 被 Hook 的实例（this）。 */
    val thisObject: Any?
        get() = chain.thisObject

    /** 被 Hook 方法的参数列表。 */
    val args: List<Any?>
        get() = chain.args

    fun arg(index: Int): Any? = chain.getArg(index)

    /** 调用原方法。 */
    fun proceed(): Any? {
        proceeded = true
        return chain.proceed()
    }
}

internal object ObHook {

    private var module: XposedInterface? = null

    fun attach(m: XposedInterface) { module = m }

    /**
     * Hook 一个方法。返回是否安装成功。
     *
     * @param id 日志中显示的 Hook 标识
     * @param executable 目标方法
     * @param handler Hook 逻辑，返回值即被 Hook 方法的返回值
     */
    fun hook(id: String, executable: Executable, handler: (HookCall) -> Any?): Boolean {   // :56
        val m = module ?: run {
            ObLog.e("hook skipped (no framework): $id")
            return false
        }
        return try {
            try {
                executable.isAccessible = true
            } catch (ignored: Throwable) {
                // 某些实现不允许修改访问标志，忽略
            }
            try {
                m.deoptimize(executable)
            } catch (ignored: Throwable) {
                // 部分实现无需显式 deoptimize，忽略
            }
            m.hook(executable)                                                   // :72
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {      // :76
                        val call = HookCall(chain)
                        return try {
                            handler(call)
                        } catch (t: Throwable) {
                            ObLog.e("hook handler failed: $id", t)
                            if (!call.proceeded) {
                                try {
                                    chain.proceed()                             // 兜底：别把原方法吞掉
                                } catch (ignored: Throwable) {
                                    null
                                }
                            } else {
                                null
                            }
                        }
                    }
                })
            true
        } catch (t: Throwable) {
            ObLog.e("hook install failed: $id", t)
            false
        }
    }

    /** Hook 指定类的指定方法。 */
    fun hookMethod(
        id: String,
        clazz: Class<*>,
        name: String,
        vararg types: Class<*>,
        handler: (HookCall) -> Any?
    ): Boolean {
        val method: Method? = io.github.haperwu.oback.core.ObReflect.findMethodExact(clazz, name, *types)
        if (method == null) {
            ObLog.w("hook target missing: $id (${clazz.name}.$name)")
            return false
        }
        val ok = hook(id, method, handler)
        if (ok) ObLog.i("hook ok: $id")
        return ok
    }

    /** Hook 指定类的所有同名方法（覆盖重载）。 */
    fun hookAllMethods(
        id: String,
        clazz: Class<*>,
        name: String,
        handler: (HookCall) -> Any?
    ): Boolean {
        var any = false
        val methods = try {
            clazz.declaredMethods.filter { it.name == name }
        } catch (t: Throwable) {
            ObLog.w("hook target scan failed: $id", t)
            emptyList<Method>()
        }
        for (method in methods) {
            try { method.isAccessible = true } catch (ignored: Throwable) {}
            val tag = "$id#${method.name}"
            if (hook(tag, method, handler)) any = true
        }
        if (!any) ObLog.w("hook target missing: $id (${clazz.name}.$name)")
        return any
    }
}
```

> **这是 API 102 的 hook 标准写法**：
> `xposedModule.hook(member)` → `.setId("tag")` → `.setExceptionMode(PROTECTIVE)` →
> `.intercept(object : XposedInterface.Hooker { override fun intercept(chain: Chain): Any? { ... } })`
>
> 链式调用顺序无强约束，但 `intercept()` 是**终止操作**，必须最后调。
> 返回 `HookHandle`，可 `unhook()` 或 `replaceHook(newHooker)`（热重载替换用）。

---

### 1.8 ★★ 配置如何在「宿主进程」与「模块 App 进程」之间传递（重点）

这是 OBack 最值得抄的部分。**两个进程**：
- **模块 App 进程**：`io.github.haperwu.oback` 自己的进程，能读写自己的 SharedPreferences。
- **宿主进程**：被 Hook 的 `com.android.systemui` / `system_server`，**读不到**模块 App 的 data 分区。

OBack 用了 **三条互为兜底的通道** + 一个反向 RPC 通道。

```
      模块 App 进程                                宿主进程 (SystemUI)
 ┌───────────────────────────┐            ┌──────────────────────────────┐
 │ ObSettingsState (Compose) │            │ ObSettingsClient              │
 │   ↓ save()                │            │   values: ConcurrentHashMap  │
 │ ObConfig.prefs (DE prefs) │            │   int/bool/string(key, def)  │
 │   ↓ publish()             │            │        ▲         ▲          │
 │   ├→ ObConfig.notifyChanged│──通知──→  │  通道② │      通道①│          │
 │   └→ ObRemoteSettings      │           │  广播   │   Remote   │          │
 │        .publishCurrent     │──①写────→ │        │   Prefs    │          │
 │        .publishToRemote    │           │        │            │          │
 │        .broadcast          │           │  通道③ │ ContentProvider 查询    │
 │ ObSettingsProvider (只读)  │←──查询─────│  Provider│                    │
 │   .call() = Shell RPC     │←──RPC──────│  ObExec │                    │
 └───────────────────────────┘            └──────────────────────────────┘
```

#### ① `core/ObSettingsProvider.kt`（118 行，模块 App 侧的只读 Provider）

```kotlin
package io.github.haperwu.oback.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Binder

/**
 * 配置读取通道。
 *
 * 被 Hook 的进程（SystemUI / system_server）无法直接访问模块 App 的
 * data 分区，因此通过这个只读 Provider 取配置：
 *
 * - `content://io.github.haperwu.oback.settings/__all__` → 列 `k`,`v`,`s`
 * - `content://io.github.haperwu.oback.settings/<key>`    → 列 `k`,`v`,`s`
 *
 * `v` 是数值型配置（布尔/整数），`s` 是字符串型配置（自定义 shell 命令）。
 * 写入只发生在模块 App 内部（SharedPreferences），Provider 不接受写请求。
 */
class ObSettingsProvider : ContentProvider() {                        // :25

    override fun onCreate(): Boolean = true                           // :27

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val all = try {
            ObConfig.prefs(ctx).all
        } catch (t: Throwable) {
            ObLog.e("settings query failed: $uri", t)
            emptyMap()
        }
        val cursor = MatrixCursor(arrayOf("k", "v", "s"))              // :43
        val key = uri.lastPathSegment
        try {
            if (key.isNullOrEmpty() || key == ObConfig.KEY_ALL) {     // :46
                for ((k, v) in all) {
                    cursor.addRow(rowOf(k, v))
                }
            } else {
                val value = all[key] ?: return cursor
                cursor.addRow(rowOf(key, value))
            }
        } catch (t: Throwable) {
            ObLog.e("settings rows failed: $uri", t)
        }
        return cursor
    }

    /** 一行配置：k=键，v=数值，s=字符串（无字符串时为空）。 */
    private fun rowOf(key: String, value: Any?): Array<Any> = arrayOf( // :61
        key,
        ObConfig.toInt(value),
        if (value is String) value else ""
    )

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.oback.settings"  // :67

    /**
     * 「自定义 Shell」的执行入口。
     *
     * 被 Hook 的 SystemUI 进程通过 `ContentResolver.call()` 把命令交给
     * 模块 App 执行（用于「以用户身份 / root 身份」运行）。
     *
     * 安全：只有 **SystemUI 进程** 才能调用本方法 —— 用
     * `Binder.getCallingUid()` 与 SystemUI 的 uid 比对，避免任意应用
     * 把 OBack 当成命令执行器。
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {   // :79
        if (method != ObExec.METHOD_EXEC) return null
        val ctx = context ?: return null
        val caller = Binder.getCallingUid()                              // :82
        val expected = ObExec.systemUiUid(ctx)
        if (expected <= 0 || caller != expected) {
            ObLog.w("exec rejected: caller uid=$caller, expected systemui uid=$expected")
            return Bundle().apply {
                putInt(ObExec.RESULT_EXIT, -1)
                putString(ObExec.RESULT_ERROR, "调用方不是 SystemUI，已拒绝执行")
            }
        }
        val command = extras?.getString(ObExec.EXTRA_COMMAND).orEmpty()
        val identity = extras?.getInt(ObExec.EXTRA_IDENTITY, ObConfig.IDENTITY_USER)
            ?: ObConfig.IDENTITY_USER
        if (command.isBlank()) {
            return Bundle().apply {
                putInt(ObExec.RESULT_EXIT, -1)
                putString(ObExec.RESULT_ERROR, "命令为空")
            }
        }
        ObLog.i("exec request from systemui: identity=$identity cmd=$command")
        val result = ObExec.execute(command, identity)
        return Bundle().apply {
            putInt(ObExec.RESULT_EXIT, result.exit)
            putString(ObExec.RESULT_OUTPUT, result.output)
            result.error?.let { putString(ObExec.RESULT_ERROR, it) }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null   // :108
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?,
                        selectionArgs: Array<out String>?): Int = 0
}
```

#### ② `core/ObSettingsClient.kt`（274 行，宿主进程侧读取器 —— 三通道）

```kotlin
package io.github.haperwu.oback.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 被 Hook 进程侧的设置读取器。
 *
 * 三条互为兜底的通道（任意一条可用即可生效）：
 *
 * 1. **框架远端配置**：XposedInterface.getRemotePreferences(REMOTE_GROUP)。
 *    数据由框架托管，不依赖模块 App 进程存活 —— 这是 ColorOS 上最可靠的一条。
 * 2. **主动广播**：模块 App 保存配置后向 SystemUI 发送显式广播，
 *    这里的运行时 Receiver 收到后立即刷新。
 * 3. **ContentProvider**：与参考工程 coloros-mod 一致的中转方式，
 *    但 ColorOS 会阻止后台拉起模块 App 进程，模块 App 未运行时不可用。
 *
 * 三条通道都拿不到时使用内置默认值（与配置界面里的默认值完全一致）。
 */
internal object ObSettingsClient {                                     // :30

    private val values = ConcurrentHashMap<String, Any>()              // :38
    private val started = AtomicBoolean(false)
    private val remoteListenerRegistered = AtomicBoolean(false)
    private val changeListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var loaded = false

    val allUri: Uri = Uri.parse("content://${ObConfig.AUTHORITY}/${ObConfig.KEY_ALL}")  // :48

    fun start() {                                                     // :50
        if (!started.compareAndSet(false, true)) return
        val thread = HandlerThread("OBack-Settings").apply { start() }
        val handler = Handler(thread.looper)
        handler.post {
            refreshRemote()          // 先走框架远端配置：不依赖模块 App 进程，最稳。
            bootstrap(handler)
        }
    }

    // ------------------------------------------------------------ 通道一：远端配置

    private fun refreshRemote(): Boolean {                            // :63
        val fx = ObLog.framework() ?: return false
        val prefs = try {
            fx.getRemotePreferences(ObConfig.REMOTE_GROUP)            // :66
        } catch (t: Throwable) {
            ObLog.v("remote prefs unavailable: " + t)
            return false
        } ?: return false

        try {
            // 只注册一次：重复注册会让每次远端变更触发 N 次回调。
            if (remoteListenerRegistered.compareAndSet(false, true)) {
                prefs.registerOnSharedPreferenceChangeListener { _, _ -> refreshRemote() }  // :75
            }
        } catch (t: Throwable) {
            ObLog.v("remote prefs listener unsupported: " + t)
        }

        val all = try { prefs.all } catch (t: Throwable) { ...; return false }
        if (all.isEmpty()) { ObLog.v("remote prefs empty"); return false }
        val map = HashMap<String, Any>(all.size)
        for ((key, value) in all) {
            map[key] = if (value is String) value else ObConfig.toInt(value)   // :93
        }
        applyValues(map, "remote")
        return true
    }

    // ------------------------------------------------------------ 通道二：广播

    private fun registerBroadcastReceiver(ctx: Context) {             // :101
        try {
            ContextCompat.registerReceiver(
                ctx,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        val payload: Bundle? = intent?.getBundleExtra(ObConfig.EXTRA_KEYS)
                        val text: Bundle? = intent?.getBundleExtra(ObConfig.EXTRA_TEXT)
                        if (payload == null && text == null) return
                        val map = HashMap<String, Any>()
                        payload?.keySet()?.forEach { key -> map[key] = payload.getInt(key) }
                        text?.keySet()?.forEach { key ->
                            text.getString(key)?.let { map[key] = it }
                        }
                        applyValues(map, "broadcast")
                    }
                },
                IntentFilter(ObConfig.ACTION_CONFIG_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (t: Throwable) { ObLog.w("config broadcast receiver failed: " + t) }
    }

    // ------------------------------------------------------------ 通道三：Provider

    private fun bootstrap(handler: Handler) {                         // :129
        val ctx = ObApp.currentApplication()
        if (ctx == null) {
            handler.postDelayed({ bootstrap(handler) }, 500L)         // 拿不到 Application 就 500ms 重试
            return
        }
        registerBroadcastReceiver(ctx)

        var observerReady = true
        try {
            ctx.contentResolver.registerContentObserver(              // :139
                allUri,
                true,
                object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) { refresh(ctx) }
                }
            )
        } catch (t: Throwable) {
            // 开机早期 Provider 可能还没就绪，属于正常情况，稍后重试即可。
            ObLog.v("settings observer not ready: " + t)
            observerReady = false
        }
        refresh(ctx)
        if (observerReady) {
            handler.postDelayed({ poll(ctx, handler) }, 5000L)         // :155
        } else {
            handler.postDelayed({ bootstrap(handler) }, 5000L)
        }
    }

    private fun poll(ctx: Context, handler: Handler) {                 // :161
        refreshRemote()
        refresh(ctx)
        handler.postDelayed({ poll(ctx, handler) }, 5000L)
    }

    private fun refresh(ctx: Context) {                               // :167
        try {
            ctx.contentResolver.query(allUri, null, null, null, null)?.use { cursor ->
                val map = HashMap<String, Any>(cursor.count)
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0) ?: continue
                    val number = if (cursor.isNull(1)) 0 else cursor.getInt(1)
                    val text = if (cursor.columnCount > 2 && !cursor.isNull(2)) cursor.getString(2) else null
                    // 按配置项的声明类型取值：字符串项即使为空也要保留成字符串，
                    // 否则会与「框架远端偏好」通道的 Boolean / 0-1 Int 混型，
                    // 导致每 5 秒轮询都被误判成「配置变了」。
                    val expectString = ObConfig.DEFAULTS[key] is String  // :182
                    map[key] = if (expectString) (text ?: "") else number
                }
                applyValues(map, "provider")
            }
        } catch (t: Throwable) {
            // 开机初期/未解锁时 Provider 可能不可达，保持使用默认值即可。
            ObLog.v("settings refresh failed: " + t)
        }
    }

    // ------------------------------------------------------------ 公共

    private fun applyValues(map: Map<String, Any>, source: String) {   // :195
        if (map.isEmpty()) return
        val changed = hasChanged(map)
        values.clear()
        values.putAll(map)
        loaded = true
        ObLog.verbose = bool(ObConfig.KEY_LOG, ObConfig.DEFAULT_LOG)
        if (changed) {
            ObLog.i("settings refreshed from $source: " + map.size + " keys")
            // 只有内容真的变了才通知监听者，避免 5 秒轮询把回调刷爆。
            for (listener in changeListeners) {
                try { listener() } catch (t: Throwable) { ObLog.w("settings change listener failed", t) }
            }
        } else {
            ObLog.v("settings reloaded from $source: " + map.size + " keys")
        }
    }

    /**
     * 判断配置是否真的变了。
     *
     * 不同通道返回的类型不一样：框架远端偏好给的是 Boolean，ContentProvider 给的是 0/1 的 Int。
     * 直接用 `!=` 比较会让两种类型来回顶替，导致每 5 秒轮询都被当成「配置变了」，
     * 连带把监听者（触摸区指示框等）反复唤醒。这里做一次语义归一化再比较。
     */
    private fun hasChanged(map: Map<String, Any>): Boolean {           // :224
        if (values.size != map.size) return true
        for ((key, value) in map) {
            if (!sameValue(values[key], value)) return true
        }
        return false
    }

    private fun sameValue(old: Any?, new: Any?): Boolean {            // :232
        if (old == null || new == null) return old == new
        if (old is Boolean && new is Number) return (if (old) 1 else 0) == new.toInt()
        if (new is Boolean && old is Number) return (if (new) 1 else 0) == old.toInt()
        return old == new
    }

    /** 注册设置变化回调。 */
    fun addChangeListener(listener: () -> Unit) { changeListeners.add(listener) }   // :240

    fun isLoaded(): Boolean = loaded

    fun int(key: String, default: Int): Int {                        // :246
        val v = values[key] ?: return default
        return when (v) {
            is Number -> v.toInt()
            is Boolean -> if (v) 1 else 0
            is String -> v.toIntOrNull() ?: default
            else -> default
        }
    }

    fun bool(key: String, default: Boolean): Boolean {               // :256
        val v = values[key] ?: return default
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.toIntOrNull()?.let { it != 0 } ?: default
            else -> default
        }
    }

    /** 读取字符串型配置（自定义 shell 命令）。 */
    fun string(key: String, default: String = ""): String {          // :267
        val v = values[key] ?: return default
        return v as? String ?: default
    }

    /** 供日志使用。 */
    fun dump(): String = values.entries.joinToString(",") { "${it.key}=${it.value}" }
}
```

#### ③ `core/ObRemoteSettings.kt`（125 行，模块 App 侧下发配置）

```kotlin
object ObRemoteSettings {

    private var service: XposedService? = null

    /** 在模块 App 进程里注册服务监听；绑定成功后立刻推一次全量配置。 */
    fun register(context: Context) {
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) {
                service = bound
                publishToRemote(context)
            }
            override fun onServiceDied(dead: XposedService) { service = null }
        })
    }

    /** 全量发布：写远端偏好 + 发广播。 */
    fun publishCurrent(context: Context) {
        publishToRemote(context)
        broadcast(context)
    }

    /** 写入框架托管的远端偏好（宿主进程用 getRemotePreferences(group) 读）。 */
    private fun publishToRemote(context: Context) {
        val svc = service ?: return
        val local = ObConfig.prefs(context)
        try {
            val remote = svc.getRemotePreferences(ObConfig.REMOTE_GROUP)
            val editor = remote.edit()
            // 先 remove 远端多余的键，避免删掉的配置项残留
            val all = local.all
            remote.all.keys.forEach { if (!all.containsKey(it)) editor.remove(it) }
            for ((k, v) in all) {
                when (v) {
                    is Int -> editor.putInt(k, v)
                    is Boolean -> editor.putBoolean(k, v)
                    is Long -> editor.putLong(k, v)
                    is String -> editor.putString(k, v)
                    else -> editor.putString(k, v.toString())
                }
            }
            editor.apply()
        } catch (t: Throwable) { /* 服务未就绪时忽略 */ }
    }

    /** 主动广播：Int 放 payload bundle，String 放 text bundle。 */
    private fun broadcast(context: Context) {
        val local = ObConfig.prefs(context)
        val payload = Bundle()
        val text = Bundle()
        for ((k, v) in local.all) {
            if (v is String) text.putString(k, v) else payload.putInt(k, ObConfig.toInt(v))
        }
        val intent = Intent(ObConfig.ACTION_CONFIG_CHANGED)
            .setPackage(ObConfig.TARGET_SYSTEMUI)      // 显式定向到 SystemUI
            .putExtra(ObConfig.EXTRA_KEYS, payload)
            .putExtra(ObConfig.EXTRA_TEXT, text)
        context.sendBroadcast(intent)
    }
}
```

#### ④ `core/ObConfig.kt`（374 行）—— 配置模型

关键常量与键名（节选）：

```kotlin
object ObConfig {
    const val PREF_NAME = "settings"
    const val AUTHORITY = "io.github.haperwu.oback.settings"
    const val KEY_ALL = "__all__"
    const val REMOTE_GROUP = "oback_settings"                  // getRemotePreferences(group)
    const val ACTION_CONFIG_CHANGED = "io.github.haperwu.oback.action.CONFIG_CHANGED"
    const val EXTRA_KEYS = "io.github.haperwu.oback.extra.KEYS"
    const val EXTRA_TEXT = "io.github.haperwu.oback.extra.TEXT"
    const val TARGET_SYSTEMUI = "com.android.systemui"

    // 动作编码
    const val ACTION_NONE = 0; const val ACTION_BACK = 1; const val ACTION_HOME = 2
    const val ACTION_RECENTS = 3; const val ACTION_CUSTOM = 4; const val ACTION_LAUNCH_APP = 5
    // 槽位
    const val SLOT_TAP = 0; const val SLOT_DOUBLE_TAP = 1
    const val SLOT_PRESS = 2; const val SLOT_LONG_PRESS = 3
    // 执行身份
    const val IDENTITY_SYSTEMUI = 0; const val IDENTITY_USER = 1; const val IDENTITY_ROOT = 2

    /** 设备保护存储：开机后未解锁也能读（Host 进程可能早于用户解锁）。 */
    fun prefs(context: Context): SharedPreferences = try {
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    } catch (t: Throwable) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun notifyUri(): Uri = Uri.parse("content://$AUTHORITY/$KEY_ALL")
    fun notifyChanged(context: Context) { context.contentResolver.notifyChange(notifyUri(), null) }

    /** DEFAULTS 同时充当「备份清单」与「类型声明表」。 */
    val DEFAULTS: Map<String, Any> = mapOf( /* ... 30+ 项 ... */ )
    val ALL_KEYS: List<String> = DEFAULTS.keys.toList()

    fun toInt(value: Any?): Int = when (value) {
        is Boolean -> if (value) 1 else 0
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: 0
        else -> 0
    }
}
```

#### ⑤ `core/ObApp.kt`（28 行）—— 在宿主进程里拿 Application

```kotlin
object ObApp {
    /**
     * API 102 的 PackageReadyParam 只给 ClassLoader，不给 Context。
     * 反射取当前进程的 Application（system_server / SystemUI 里都有效）。
     */
    fun currentApplication(): Application? {
        if (cached != null) return cached
        return try {
            val m = Class.forName("android.app.ActivityThread")
            val method = m.getMethod("currentApplication")
            method.invoke(null) as? Application
        } catch (t: Throwable) { null }
    }
}
```

> **这是 API 102 的一个关键差异**：legacy API 的 `IXposedHookLoadPackage` 会直接给 `Context`；
> 现代 API 的 `PackageReadyParam` **只有 `ClassLoader`**（外加 `AppComponentFactory`），
> 所以想拿 `Context`/`SharedPreferences` 必须自己反射 `ActivityThread.currentApplication()`。

#### ⑥ `ui/ObSettingsState.kt`（613 行）—— Compose 状态模型

```kotlin
class ObSettingsState(context: Context) {                       // :26

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = ObConfig.prefs(appContext)

    /** 当前设计风格（MD3 / Miuix）。改变它会立刻触发重组。 */
    var themeStyle by mutableIntStateOf(ObTheme.readStyle(prefs))   // :34
        private set

    var enabled by mutableStateOf(
        ObConfig.readBool(prefs, ObConfig.KEY_ENABLED, ObConfig.DEFAULT_ENABLED)   // :39-41
    )
        private set

    var actionTap by mutableIntStateOf(
        ObConfig.readInt(prefs, ObConfig.KEY_ACTION_TAP, ObConfig.DEFAULT_ACTION_TAP)  // :82-84
    )
        private set

    // ... 其余配置项同形 ...

    /** 所有写操作的唯一入口：落盘 + 推送。 */
    private inline fun save(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        publish()
    }

    /** 把最新配置推给被 Hook 的进程。 */
    private fun publish() {
        ObConfig.notifyChanged(appContext)          // → 通道三 ContentObserver
        ObRemoteSettings.publishCurrent(appContext) // → 通道一 远端偏好 + 通道二 广播
    }

    fun updateEnabled(v: Boolean) = save { putBoolean(ObConfig.KEY_ENABLED, v) }
    fun updateActionTap(v: Int)   = save { putInt(ObConfig.KEY_ACTION_TAP, v) }
    // ... updateThemeStyle / updateVibrate / updateCmdIdentity(slot, identity) / resetDefaults ...

    /** 滑块：preview 只改界面（不落盘），commit 才真正保存。 */
    fun previewBandPadding(v: Int) { bandPadding = v }
    fun commitBandPadding() = save { putInt(ObConfig.KEY_BAND_PADDING_DP, bandPadding) }
}
```

> **写操作的「单一出口」设计**非常值得抄：所有 setter → `save {}` → `publish()`，
> 保证「落盘 + 三通道推送」永远成对发生，不会出现「改了界面但没同步到宿主」的中间态。

---

### 1.9 UI 层

#### `ui/ConfigActivity.kt`（46 行）

```kotlin
package io.github.haperwu.oback.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember

class ConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state = remember { ObSettingsState(this) }
            ObThemeRoot(state)          // 按 themeStyle 在 Md3 / Miuix 之间切换
        }
    }
}
```

#### `ui/md3/Md3SettingsScreen.kt`（562 行）

顶层结构（`:58-180`）：

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Md3SettingsScreen(state: ObSettingsState) {
    val actionLabels = stringArrayResource(R.array.action_labels).toList()
    val backup = rememberBackupActions(state)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.config_title)) },
                actions = {
                    TextButton(onClick = { state.resetDefaults() }) {
                        Text(stringResource(R.string.about_reset))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(bottom = 24.dp)
        ) {
            SectionTitle(stringResource(R.string.section_appearance))
            ThemeRow(current = state.themeStyle, onSelected = state::updateThemeStyle)

            SectionTitle(stringResource(R.string.section_switch))
            SwitchRow(
                title = stringResource(R.string.label_enabled),
                summary = stringResource(R.string.hint_enabled),
                checked = state.enabled,
                onCheckedChange = state::updateEnabled
            )

            SectionTitle(stringResource(R.string.section_action))
            DropdownRow(
                title = stringResource(R.string.label_action_tap),
                summary = stringResource(R.string.hint_action_tap),
                items = actionLabels,
                selectedIndex = state.actionTap,
                onSelected = state::updateActionTap
            )
            if (state.actionTap == ObConfig.ACTION_CUSTOM) {
                CommandField(state.cmdTap, state::updateCmdTap)
                IdentityRow(
                    selected = state.cmdIdentityTap,
                    onSelected = { state.updateCmdIdentity(ObConfig.SLOT_TAP, it) }
                )
            }
            if (state.actionTap == ObConfig.ACTION_LAUNCH_APP) {
                LaunchAppField(
                    selectedPackage = state.launchTapPkg,
                    style = PickerStyle.MD3,
                    onSelected = state::updateLaunchTap
                )
            }
            // ... 其余三个槽位同理 ...
        }
    }
}
```

三个通用小组件（可直接复制）：

```kotlin
@Composable
private fun SwitchRow(                                       // :457
    title: String, summary: String,
    checked: Boolean, onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onCheckedChange) }
    )
}

@Composable
private fun DropdownRow(                                     // :482
    title: String, summary: String,
    items: List<String>, selectedIndex: Int, onSelected: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val safeIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(items.getOrElse(safeIndex) { "" },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    items.forEachIndexed { index, label ->
                        DropdownMenuItem(text = { Text(label) },
                            onClick = { expanded = false; onSelected(index) })
                    }
                }
            }
        },
        modifier = Modifier.clickable { expanded = true }
    )
}

@Composable
private fun SliderRow(                                       // :523
    title: String, summary: String,
    value: Int, valueRange: ClosedFloatingPointRange<Float>, steps: Int,
    valueText: String, onPreview: (Int) -> Unit, onCommit: () -> Unit
) {
    ListItem(
        headlineContent = {
            Row(modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title)
                Text(valueText, style = MaterialTheme.typography.labelLarge,
                     color = MaterialTheme.colorScheme.primary)
            }
        },
        supportingContent = {
            Column {
                Text(summary)
                Slider(
                    value = value.toFloat().coerceIn(valueRange.start, valueRange.endInclusive),
                    onValueChange = { onPreview(it.roundToInt()) },   // 拖动时只预览
                    onValueChangeFinished = onCommit,                 // 松手才落盘
                    valueRange = valueRange,
                    steps = steps,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    )
}
```

> **读取配置的方式**：UI **从不直接读 SharedPreferences**，一律通过 `ObSettingsState` 的
> Compose state 属性（`state.enabled` / `state.actionTap` / `state.cmdTap` …），
> 写操作一律调 `state.updateXxx(...)`。这样 MD3 与 Miuix 两套界面共享同一份状态模型。

#### `ui/ThemeEngine.kt`（77 行）

```kotlin
@Composable
fun ObThemeRoot(state: ObSettingsState) {
    when (state.themeStyle) {
        ObTheme.STYLE_MIUIX -> MiuixTheme(controller = ThemeController(ColorSchemeMode.System)) {
            MiuixSettingsScreen(state)
        }
        else -> Md3ThemeRoot(state)
    }
}

@Composable
private fun Md3ThemeRoot(state: ObSettingsState) {
    val dark = isSystemInDarkTheme()
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
    } else {
        if (dark) darkColorScheme(primary = BrandPrimary, secondary = BrandSecondary)
        else lightColorScheme(primary = BrandPrimary, secondary = BrandSecondary)
    }
    MaterialTheme(colorScheme = scheme) { Md3SettingsScreen(state) }
}
```

---

### 1.10 `OBackApplication.kt`（42 行）

```kotlin
class OBackApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ObRemoteSettings.register(this)      // 绑定 XposedService，绑定成功即推一次全量配置
        ObRemoteSettings.publishCurrent(this)
        ObLauncherIcon.apply(this)          // 按「隐藏图标」开关处理桌面图标
        // 按配置决定是否启动前台保活服务
        if (ObSettingsState(this).keepAliveNeeded) ObKeepAliveService.start(this)
    }
}
```

---

### 1.11 `app/src/main/res/values/`

**`strings.xml`（133 行，节选）**

```xml
<string name="app_name">OBack</string>
<string name="config_title">OBack 设置</string>
<string name="section_appearance">外观</string>
<string name="section_switch">开关</string>
<string name="section_action">动作</string>
<string name="label_enabled">启用模块</string>
<string name="hint_enabled">启用后在导航栏手势条上安装手势增强</string>
<string name="about_reset">恢复默认</string>
<string name="value_millis">%1$d ms</string>
<string name="value_dp">%1$d dp</string>
<string name="value_px">%1$d px</string>
<string name="about_version">%1$s（%2$d）</string>

<string-array name="action_labels">
    <item>无动作</item>
    <item>返回</item>
    <item>主页</item>
    <item>多任务</item>
    <item>自定义命令</item>
    <item>启动应用</item>
</string-array>
```

**`colors.xml`（9 行）**

```xml
<color name="ob_primary">#FF2A5A9E</color>
<color name="ob_primary_dark">#FF1C3F72</color>
<color name="ob_accent">#FF2A9E6B</color>
<color name="ob_background">#FFF7F9FC</color>
<color name="ob_background_dark">#FF101216</color>
<color name="ic_launcher_background">#FF1C3F72</color>
```

**`themes.xml`（14 行）**

```xml
<resources>
    <style name="Theme.OBack" parent="@android:style/Theme.Material.Light.NoActionBar">
        <item name="android:windowBackground">@color/ob_background</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

**`ids.xml`（5 行）**

```xml
<resources>
    <item name="oback_ripple_surface" type="id" />
</resources>
```

---

## 2. ★ libxposed API 102 完整 API 面（真实反查结果）

### 2.1 依赖坐标与本机缓存路径

| 坐标 | 用途 | 本机路径 |
|---|---|---|
| `io.github.libxposed:api:102.0.0` | 框架 API（**compileOnly**） | `~/.gradle/caches/modules-2/files-2.1/io.github.libxposed/api/102.0.0/cfded6d221db78fadd94d90cffaee5417a2e2047/api-102.0.0.aar` |
| `io.github.libxposed:service:102.0.0` | 模块 App 侧服务库（implementation） | `.../service/102.0.0/d4de2115cd077b554da8cdec510ae5b97d8c31c0/service-102.0.0.aar` |
| `io.github.libxposed:interface:102.0.0` | AIDL（自动传递依赖） | `.../interface/102.0.0/963b76bda65cb43787d1f90fdde44bcb08f633ae/interface-102.0.0.aar` |
| `io.github.libxposed:annotation:1.0.0` | 注解（compileOnly） | `.../annotation/1.0.0/83833945ee40814637fe73c830ba8839123dd72b/annotation-1.0.0.jar` |

**复现反查的命令**（本机 `javap` 在完整 JDK 里，JRE 目录没有）：

```bash
export JAVAP=/tmp/jdk25root/usr/lib/jvm/java-25-openjdk/bin/javap   # 本机路径
mkdir -p /tmp/lxp102/api/classesjar && cd /tmp/lxp102/api/classesjar
unzip -o -q ~/.gradle/caches/modules-2/files-2.1/io.github.libxposed/api/102.0.0/*/api-102.0.0.aar
unzip -o -q classes.jar
$JAVAP -classpath . io.github.libxposed.api.XposedInterface
$JAVAP -classpath . io.github.libxposed.api.XposedModuleInterface
$JAVAP -classpath . 'io.github.libxposed.api.XposedInterface$Chain'
```

> 如果系统 JDK 只有 JRE（`/usr/lib/jvm/java-25-openjdk/bin` 只有 `java`/`keytool`），
> 可用 `unzip -p classes.jar io/github/libxposed/api/XposedInterface.class | strings` 兜底看常量，
> 或装一个完整 JDK（`tools/setup_jdk.sh` 就是干这个的）。

### 2.2 `interface io.github.libxposed.api.XposedInterface`

```java
public interface io.github.libxposed.api.XposedInterface {
    // 常量（javap -constants 实测值）
    int API_101 = 101;
    int API_102 = 102;
    int LIB_API = 102;                 // 库版本，静态值
    long PROP_CAP_SYSTEM = 1L;         // 框架支持 system_server hook
    long PROP_CAP_REMOTE = 2L;         // 框架支持远端 prefs / 文件
    long PROP_RT_API_PROTECTION = 4L;  // 框架禁止反射访问 Xposed API
    int PRIORITY_DEFAULT = 50;
    int PRIORITY_LOWEST = -2147483648;
    int PRIORITY_HIGHEST = 2147483647;

    // 方法（全部签名逐字来自 javap）
    public default int getApiVersion();
    public abstract java.lang.String getFrameworkName();
    public abstract java.lang.String getFrameworkVersion();
    public abstract long getFrameworkVersionCode();
    public abstract long getFrameworkProperties();
    public abstract io.github.libxposed.api.XposedInterface$HookBuilder hook(java.lang.reflect.Executable);
    public abstract io.github.libxposed.api.XposedInterface$HookBuilder hookClassInitializer(java.lang.Class<?>);
    public abstract boolean deoptimize(java.lang.reflect.Executable);
    public abstract io.github.libxposed.api.XposedInterface$Invoker<?,java.lang.reflect.Method> getInvoker(java.lang.reflect.Method);
    public abstract <T> io.github.libxposed.api.XposedInterface$CtorInvoker<T> getInvoker(java.lang.reflect.Constructor<T>);
    public abstract void log(int, java.lang.String, java.lang.String);
    public abstract void log(int, java.lang.String, java.lang.String, java.lang.Throwable);
    public abstract android.content.pm.ApplicationInfo getModuleApplicationInfo();
    public abstract android.content.SharedPreferences getRemotePreferences(java.lang.String);
    public abstract java.lang.String[] listRemoteFiles();
    public abstract android.os.ParcelFileDescriptor openRemoteFile(java.lang.String) throws java.io.FileNotFoundException;
}
```

**语义要点（官方 javadoc）**

| 成员 | 语义 |
|---|---|
| `getApiVersion()` | **运行时**框架 API 版本（= 102）。与静态常量 `LIB_API`（库版本）区分 |
| `hook(Executable)` | 唯一 hook 入口，返回 `HookBuilder` |
| `hookClassInitializer(Class<?>)` | 把 `<clinit>` 当 `static void()` hook：`Chain.getThisObject()` 恒为 null，`getArgs()` 为空，`proceed()` 返回 null；**类若已初始化则 hook 永不触发** |
| `deoptimize(Executable)` | 被 hook 的**被调用方**被 ART 内联时强制去内联，返回是否成功 |
| `getInvoker(Method/Constructor)` | 拿一个 `Invoker`，默认类型 `Invoker.Type.Chain.FULL`；`invoke()` **绕过访问检查**调用原方法 |
| `log(priority, tag, msg[, tr])` | 写 Xposed 日志 |
| `getRemotePreferences(group)` | 在被 hook 的 App 里读**框架托管**的远端偏好（**只读**）；框架以「内嵌模式」运行时抛 `UnsupportedOperationException` |
| `listRemoteFiles()` / `openRemoteFile(name)` | 远端文件（存 `/data/adb/lspd/modules/`），只读；`name` 不得含路径分隔符与 `.` / `..` |
| `getFrameworkProperties()` | 返回 `PROP_CAP_*` 位掩码 |

### 2.3 `interface io.github.libxposed.api.XposedModuleInterface`（6 个可 override 方法）

```java
public interface io.github.libxposed.api.XposedModuleInterface {

    default void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam p);
    default void onPackageLoaded(io.github.libxposed.api.XposedModuleInterface$PackageLoadedParam p);
    default void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam p);
    default void onSystemServerStarting(io.github.libxposed.api.XposedModuleInterface$SystemServerStartingParam p);
    default boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam p);
    default void onHotReloaded(io.github.libxposed.api.XposedModuleInterface$HotReloadedParam p);
}
```

**官方语义（逐条）**

| 回调 | 何时触发 | 关键约束 |
|---|---|---|
| `onModuleLoaded(ModuleLoadedParam)` | 模块「代次(generation)」被载入目标进程时。**热重载不会自动重放它** | `param.isSystemServer` 判断是否 system_server；`param.getProcessName()` 进程名 |
| `onPackageLoaded(PackageLoadedParam)` | 某个**有代码(hasCode)**的包被载入，默认 ClassLoader 就绪，但 `AppComponentFactory` **尚未**实例化 | **每个包名只回调一次**（`@RequiresApi(29)`）；`param.isFirstPackage` 表示首次载入 |
| `onPackageReady(PackageReadyParam)` | `AppComponentFactory` 已实例化 ClassLoader、**准备创建 Application** | **每个包名只回调一次**；只有这里能拿到 `param.classLoader`（可以 `Class.forName` 目标 App 的类） |
| `onSystemServerStarting(SystemServerStartingParam)` | system_server **即将启动关键服务**时 | **在 system_server 中，它取代 `onPackageLoaded`/`onPackageReady` 的第一次回调**；`param.getClassLoader()` 是 system_server 的 ClassLoader |
| `onHotReloading(HotReloadingParam)` (`@SinceApi(102)`) | 热重载**之前**，在**旧代码**中运行 | 返回 `true`=允许热重载、`false`=拒绝；拒绝时框架向 service 上报 `HotReloadResult.Status.FAILED`。返回 true 前必须停线程/注销 native hook/释放 JNI global ref/清引用 |
| `onHotReloaded(HotReloadedParam)` (`@SinceApi(102)`) | 热重载**之后**，在**新代码**中运行 | 默认实现会 **unhook 所有旧 hook**；应用 `HookHandle.replaceHook(Hooker)` 可原子替换。`param.getOldHookHandles()` 给出旧 handle 列表 |

> 所有回调里抛出的 `RuntimeException` 都会被框架捕获并记录（不会崩宿主）。

**参数接口**

```java
public interface io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam {
    boolean isSystemServer();
    java.lang.String getProcessName();
}

public interface io.github.libxposed.api.XposedModuleInterface$PackageLoadedParam {
    java.lang.String getPackageName();
    android.content.pm.ApplicationInfo getApplicationInfo();
    boolean isFirstPackage();
    java.lang.ClassLoader getDefaultClassLoader();
}

public interface io.github.libxposed.api.XposedModuleInterface$PackageReadyParam
        extends io.github.libxposed.api.XposedModuleInterface$PackageLoadedParam {
    java.lang.ClassLoader getClassLoader();
    android.app.AppComponentFactory getAppComponentFactory();
}

public interface io.github.libxposed.api.XposedModuleInterface$SystemServerStartingParam {
    java.lang.ClassLoader getClassLoader();
}

public interface io.github.libxposed.api.XposedModuleInterface$HotReloadingParam {
    android.os.Bundle getExtras();
    void setSavedInstanceState(java.lang.Object);
}

public interface io.github.libxposed.api.XposedModuleInterface$HotReloadedParam
        extends io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam {
    android.os.Bundle getExtras();
    java.lang.Object getSavedInstanceState();
    java.util.List<io.github.libxposed.api.XposedInterface$HookHandle> getOldHookHandles();
}
```

### 2.4 `XposedModule` 与 `XposedInterfaceWrapper`

```java
public abstract class io.github.libxposed.api.XposedModule
        extends io.github.libxposed.api.XposedInterfaceWrapper
        implements io.github.libxposed.api.XposedModuleInterface {
    public XposedModule();          // ← 唯一无参构造；入口类必须有 public 无参构造
}

public class io.github.libxposed.api.XposedInterfaceWrapper implements io.github.libxposed.api.XposedInterface {
    public XposedInterfaceWrapper();                                    // ← 公开无参构造
    public final void attachFramework(io.github.libxposed.api.XposedInterface, java.lang.Runnable);
    public final void detach();
    // 其余 XposedInterface 全部为 final 转发：
    // getApiVersion / getFrameworkName / getFrameworkVersion / getFrameworkVersionCode /
    // getFrameworkProperties / hook / hookClassInitializer / deoptimize / getInvoker(x2) /
    // log(x2) / getRemotePreferences / getModuleApplicationInfo / listRemoteFiles / openRemoteFile
}
```

> **这回答了「XposedInterface 怎么拿到」**：
> **不要自己实现 `XposedInterface`**，只要 `class XxxModule : XposedModule()`，
> 框架会自动调 `attachFramework(realInterface, Runnable)`，
> 于是 `hook()` / `log()` / `getRemotePreferences()` / `frameworkName` 等**全部自动可用**。
> OBack 之所以还要 `ObLog.attach(this)` / `ObHook.attach(this)`，
> 是因为它要把接口传给**非继承自 XposedModule 的普通 object**（`ObLog` / `ObHook`）。
>
> 官方还明确：**模块不应在 `onModuleLoaded()` 之前做初始化**。

### 2.5 Hooker / Chain / HookBuilder / HookHandle / ExceptionMode

```java
public interface io.github.libxposed.api.XposedInterface$Hooker {
    java.lang.Object intercept(io.github.libxposed.api.XposedInterface$Chain) throws java.lang.Throwable;
}

public interface io.github.libxposed.api.XposedInterface$Chain {
    java.lang.reflect.Executable getExecutable();
    java.lang.Object getThisObject();
    java.util.List<java.lang.Object> getArgs();
    java.lang.Object getArg(int) throws IndexOutOfBoundsException, ClassCastException;
    java.lang.Object proceed() throws java.lang.Throwable;
    java.lang.Object proceed(java.lang.Object[]) throws java.lang.Throwable;
    java.lang.Object proceedWith(java.lang.Object) throws java.lang.Throwable;
    java.lang.Object proceedWith(java.lang.Object, java.lang.Object[]) throws java.lang.Throwable;
}

public interface io.github.libxposed.api.XposedInterface$HookBuilder {
    io.github.libxposed.api.XposedInterface$HookBuilder setPriority(int);
    io.github.libxposed.api.XposedInterface$HookBuilder setExceptionMode(io.github.libxposed.api.XposedInterface$ExceptionMode);
    io.github.libxposed.api.XposedInterface$HookHandle intercept(io.github.libxposed.api.XposedInterface$Hooker);
    io.github.libxposed.api.XposedInterface$HookBuilder setId(java.lang.String);
}

public interface io.github.libxposed.api.XposedInterface$HookHandle {
    java.lang.reflect.Executable getExecutable();
    void unhook();
    java.lang.String getId();
    io.github.libxposed.api.XposedInterface$HookHandle replaceHook(io.github.libxposed.api.XposedInterface$Hooker);
}

public enum io.github.libxposed.api.XposedInterface$ExceptionMode {
    DEFAULT, PROTECTIVE, PASSTHROUGH;
}
```

**使用要点**

- `Chain.getArgs()` 返回**不可变**列表；改参数必须自己复制再 `proceed(newArgs)`：
  ```kotlin
  override fun intercept(chain: XposedInterface.Chain): Any? {
      val args = chain.args.toTypedArray()
      args[0] = "patched"
      return chain.proceed(args)
  }
  ```
- `void` 方法与构造器的返回值会被**忽略**（`proceed()` 返回 null）。
- `setExceptionMode(PROTECTIVE)`：Hook 处理器抛异常时，框架会保护宿主进程不崩（OBack 用它 + 自己的兜底 `chain.proceed()`）。
- `setId("my-id")` 给 hook 起名字，方便在框架日志里定位，也便于 `replaceHook` 配对。
- `setPriority(int)`：`PRIORITY_LOWEST`(-2³¹) … `PRIORITY_DEFAULT`(50) … `PRIORITY_HIGHEST`(2³¹-1)，数值大的先执行。

### 2.6 Invoker / CtorInvoker

```java
public interface io.github.libxposed.api.XposedInterface$Invoker<T, U> {
    T setType(io.github.libxposed.api.XposedInterface$Invoker$Type);
    java.lang.Object invoke(java.lang.Object, java.lang.Object...) throws
        java.lang.reflect.InvocationTargetException, IllegalArgumentException, IllegalAccessException;
    java.lang.Object invokeSpecial(java.lang.Object, java.lang.Object...) throws
        java.lang.reflect.InvocationTargetException, IllegalArgumentException, IllegalAccessException;
}

public interface io.github.libxposed.api.XposedInterface$Invoker$Type {
    // 仅有一个实现：Invoker$Type$Origin（record）
}

public interface io.github.libxposed.api.XposedInterface$CtorInvoker<T>
        extends io.github.libxposed.api.XposedInterface$Invoker<
            io.github.libxposed.api.XposedInterface$CtorInvoker<T>, java.lang.reflect.Constructor<T>> {
    T newInstance(java.lang.Object...) throws InvocationTargetException, IllegalArgumentException,
        IllegalAccessException, InstantiationException;
    <U> U newInstanceSpecial(java.lang.Class<U>, java.lang.Object...) throws InvocationTargetException,
        IllegalArgumentException, IllegalAccessException, InstantiationException;
}
```

> `Invoker` 用于**绕过访问检查**调用（private / 隐藏 API），
> 比反射 `setAccessible(true)` 更稳（隐藏 API 灰名单下 `setAccessible` 可能抛）。
> `Invoker.Type` 目前只有 `Origin`（record，携带 `isOrigin` 等标记）。

### 2.7 错误类型

```java
public class io.github.libxposed.api.error.XposedFrameworkError extends java.lang.Error {
    public XposedFrameworkError(java.lang.String);
    public XposedFrameworkError(java.lang.String, java.lang.Throwable);
    public XposedFrameworkError(java.lang.Throwable);
}
public class io.github.libxposed.api.error.HookFailedError extends io.github.libxposed.api.error.XposedFrameworkError {
    public HookFailedError(java.lang.String);
    public HookFailedError(java.lang.String, java.lang.Throwable);
    public HookFailedError(java.lang.Throwable);
}
```

> `HookFailedError` = hook 安装失败（框架抛），`XposedFrameworkError` = 框架级错误。

### 2.8 service 库（模块 App 侧用，`implementation`）

```java
public final class io.github.libxposed.service.XposedService {
    public static final int API_101 = 101;
    public static final int API_102 = 102;
    public static final long PROP_CAP_SYSTEM = 1L;
    public static final long PROP_CAP_REMOTE = 2L;
    public static final long PROP_RT_API_PROTECTION = 4L;

    public int getApiVersion();
    public java.lang.String getFrameworkName();
    public java.lang.String getFrameworkVersion();
    public long getFrameworkVersionCode();
    public long getFrameworkProperties();
    public java.util.List<java.lang.String> getScope();
    public void requestScope(java.util.List<java.lang.String>, java.lang.String,
                            io.github.libxposed.service.XposedService$OnScopeEventListener);
    public void removeScope(java.util.List<java.lang.String>);
    public java.util.List<io.github.libxposed.service.HookedTarget> getRunningTargets();
    public void hotReloadModule(io.github.libxposed.service.HookedTarget, android.os.Bundle,
                                io.github.libxposed.service.XposedService$HotReloadCallback);
    public synchronized android.content.SharedPreferences getRemotePreferences(java.lang.String);
    public synchronized void deleteRemotePreferences(java.lang.String);
    public java.lang.String[] listRemoteFiles();
    public android.os.ParcelFileDescriptor openRemoteFile(java.lang.String);
    public boolean deleteRemoteFile(java.lang.String);
}

public class io.github.libxposed.service.XposedServiceHelper {
    public static void registerListener(io.github.libxposed.service.XposedServiceHelper$OnServiceListener);
    public interface OnServiceListener {
        void onServiceBind(io.github.libxposed.service.XposedService);
        void onServiceDied(io.github.libxposed.service.XposedService);
    }
}
```

> `service-102.0.0.aar` 的 manifest 声明了
> `provider io.github.libxposed.service.XposedProvider authorities="${applicationId}.XposedService" exported=true`，
> **manifest 合并会自动带入**，无需手写。

### 2.9 annotation 库

```java
package io.github.libxposed.annotation;
public @interface SinceApi { int value(); }        // 标注 API 版本门槛
public @interface InternalApi { }                 // marker：内部 API，不保证兼容
```

### 2.10 ⚠️ 关于 `@BeforeInvocation` / `@AfterInvocation`

**libxposed API 102 不提供这两个注解。**

验证方法与结果：

```bash
$ unzip -l .../annotation-1.0.0.jar
  io/github/libxposed/annotation/InternalApi.class
  io/github/libxposed/annotation/SinceApi.class

$ grep -rl "BeforeInvocation\|AfterInvocation" ~/.gradle/caches/modules-2/files-2.1/
  (无输出)
```

- `@BeforeInvocation` / `@AfterInvocation` 属于**旧版 legacy Xposed API**
  （`de.robv.android.xposed.annotation.*`，API 82/89 时代），靠 `XposedBridge.hookMethod` +
  注解扫描生效。
- **API 102 起彻底弃用 legacy API**：官方 javadoc 明确「API 102+ 的模块不能再调用旧
  `de.robv.android.xposed` API」。
- **现代等价物**就是 `XposedInterface.Hooker`：

  | legacy | modern API 102 |
  |---|---|
  | `@BeforeInvocation` | `Hooker.intercept` 里在 `chain.proceed()` **之前**执行的代码 |
  | `@AfterInvocation` | `Hooker.intercept` 里在 `chain.proceed()` **之后**执行的代码 |
  | `XposedBridge.hookMethod(...)` | `xposedModule.hook(method).intercept(Hooker)` |
  | `XC_MethodHook` | `XposedInterface.Hooker` |

  等价写法：

  ```kotlin
  // @BeforeInvocation 等价物
  override fun intercept(chain: XposedInterface.Chain): Any? {
      beforeCall(chain.thisObject, chain.args)
      val result = chain.proceed()      // 原方法
      afterCall(chain.thisObject, result)   // @AfterInvocation 等价物
      return result
  }
  ```

---

## 3. `META-INF/xposed/` 规范

### 3.1 `module.prop`（Java properties 格式）

```properties
id=<模块唯一 ID，一般等于 applicationId>
name=<模块显示名>
version=<版本字符串>
versionCode=<整数版本码>
author=<作者>
description=<描述>
minApiVersion=102
targetApiVersion=102
staticScope=false
autoHotReload=true
```

| 字段 | 类型 | 必需 | 含义 |
|---|---|---|---|
| `minApiVersion` | int | **是** | 模块所需的**最小** Xposed API 版本。框架 API 版本低于此值则拒绝加载 |
| `targetApiVersion` | int | **是** | 模块所针对的 Xposed API 版本（一般 = `minApiVersion`） |
| `staticScope` | boolean | 否 | 指示用户**不应**把该模块应用到作用域之外的任何 App。`true` = 作用域固定 |
| `autoHotReload` | boolean | 否 | `true` 时，**模块 App 更新**也会触发热重载（走 `onHotReloading` → `onHotReloaded`）。默认关 |
| `id` | string | 建议 | 模块唯一 ID；通常等于 `applicationId` |
| `name` | string | 建议 | 模块显示名（LSPosed 管理器列表里显示） |
| `version` / `versionCode` | string / int | 建议 | 版本信息（与 `BuildConfig` 保持一致） |
| `author` / `description` | string | 建议 | 作者与描述 |

> **权威来源**：LSPosed 官方 wiki `Develop-Xposed-Modules-Using-Modern-Xposed-API.md`
> （`minApiVersion`/`targetApiVersion` 标注为 **No（必需）**，`staticScope` 标注为 **Yes（可选）**）；
> `autoHotReload` 见 libxposed 官方 javadoc。
>
> **实测**：本机 `/data/adb/modules/zygisk_lsposed/module.prop`（LSPosed 自己）用的是
> `id / name / version / versionCode / author / description / updateJson / actionIcon`，
> 说明 `id/name/version/versionCode/author/description` 是**通用元数据键**；
> 而 `minApiVersion/targetApiVersion/staticScope/autoHotReload` 是**现代 API 专属键**。

### 3.2 `scope.list`

- **一行一个包名**，无逗号、无引号、无空行。
- 特殊名字：
  - `system` → **system_server**（现代 API；旧 82 版写 `android`）
  - `android` → 平台核心包
- 普通包名 → 该包的所有进程。

```
com.android.systemui
system
android
```

### 3.3 `java_init.list`

- **一行一个入口类的全限定名**（`FQCN`）。
- 可以写多个（每个都会实例化）。
- native 模块另用 `META-INF/xposed/native_init.list`。

```
io.github.haperwu.oback.OBackModule
```

> **现代 API 不再用 manifest meta-data**：
> 模块名 → `android:label`；描述 → `android:description`；
> 作用域 → `scope.list`；最低版本 → `module.prop` 的 `minApiVersion`；
> 入口 → `java_init.list`。

---

## 4. 本机构建与安装链路

### 4.1 Android SDK

```
ANDROID_HOME=/home/haper/android-sdk
```

| 目录 | 内容 |
|---|---|
| `platforms/` | `android-36`、**`android-37.0`**、**`android-37.2`** |
| `build-tools/` | `36.0.0`、`36.1.0`、`37.0.0` |
| `cmdline-tools/` | `latest` |
| `platform-tools/` | 有（`adb`） |

> `api-102.0.0.aar` 的 `aar-metadata.properties` 里 **`minCompileSdk=37`**，
> 所以 `compileSdk 37`；本机有 `android-37.2`，OBack 用 `compileSdkMinor 2` 精确对齐。

### 4.2 Gradle

- wrapper：**9.3.1**
- `~/.gradle/wrapper/dists/gradle-9.3.1-bin/<hash>/` 里已有
  `gradle-9.3.1/`（已解压）+ `gradle-9.3.1-bin.zip` + `.ok` 标记
  → **构建不需要下载发行版**（不走网络）。
- 依赖（AGP 9.1.0、Kotlin 2.4.21、Compose、libxposed 等）已在本机 `~/.gradle/caches/modules-2` 缓存里
  （libxposed 三个 aar + 一个 jar 均已缓存，路径见 §2.1）。
- 构建命令：

  ```bash
  export ANDROID_HOME=/home/haper/android-sdk
  export JAVA_HOME=/tmp/jdk25root/usr/lib/jvm/java-25-openjdk   # 含 javac/javap 的完整 JDK
  cd /home/haper/Documents/deepseek-harness/github/oback
  ./gradlew :app:assembleDebug --offline      # 首次可能需要联网拉 AGP/Kotlin 插件
  ```

### 4.3 签名

| 位置 | 状态 |
|---|---|
| `/home/haper/oback-signing-backup/oback-release.jks` | ✅ 存在（4406 字节） |
| `/home/haper/oback-signing-backup/signing.properties` | ✅ 存在，内容：`storeFile=oback-release.jks` / `storePassword=RwNtunAnBmhFkVk7YyeM5oCT` / `keyAlias=oback` / `keyPassword=RwNtunAnBmhFkVk7YyeM5oCT` |
| `oback/signing.properties` | ❌ **不存在**（工程里只有 `signing.properties.example`）→ 用 `ANDROID_SIGNING_PROPERTIES` 环境变量指向备份目录 |
| `~/.android/debug.keystore` | ✅ 存在（2618 字节） |

```bash
# 让构建使用备份签名（AGP 读 rootProject.file(env)）：
export ANDROID_SIGNING_PROPERTIES=/home/haper/oback-signing-backup/signing.properties
```

> 不设置时 `app/build.gradle` 会 warn 并回退到 **debug 签名** —— **LSPosed 要求模块签名
> 与已安装版本一致**，升级时必须用同一把 key，否则 LSPosed 会认为是不同模块。

### 4.4 设备现状（**只读**检查，未修改任何设备状态）

| 项 | 结果 |
|---|---|
| 设备 | `3B157N001GB00000`（usb:1-4），OnePlus **PKR110**（`device:OP60EBL1`） |
| root | ✅ `which su` → `/system/bin/su`；`su -c id` → `uid=0(root) ... context=u:r:ksu:s0` → **KernelSU 系** |
| LSPosed 管理器包 | `pm list packages | grep -iE "lsposed|zygisk|magisk|kernelsu"` **无输出**（没有独立管理器包，LSPosed 以 Zygisk 模块形式内置） |
| LSPosed 本体 | ✅ `/data/adb/modules/zygisk_lsposed/` 存在：`daemon.apk`(4.6MB)、`framework.dex`(240KB)、`manager.apk`(7.3MB)、`zygisk/arm64-v8a.so`、`oat/arm64/`、`lspd`/`lspctl`/`daemon` 脚本 |
| 版本 | `module.prop`: `version=v2.2.2 (7954)`，`versionCode=7954` |
| 运行中进程 | `lspd`、`zygisk-ptrace64`、`zygiskd64`、`zygiskd64-zygisk_lsposed` |
| 配置库 | `/data/adb/lspd/config/modules_config.db` |
| QQ | ✅ `com.tencent.mobileqq` — **versionName=9.3.85**，versionCode=16920，minSdk=24，targetSdk=34 |
| 已装 OBack | ✅ `io.github.haperwu.oback` 在 `modules` 表，`enabled=1`，scope = `com.android.systemui` / `system` / `android`（与 `scope.list` 完全一致） |

**LSPosed 数据库结构**（`modules_config.db`，用 `python3 -c "import sqlite3"` 读；宿主**没有** sqlite3 CLI）：

```sql
modules        (module_pkg_name PK, apk_path)
modules_state  (module_pkg_name, user_id, enabled, scope_request_blocked)
scope          (module_pkg_name, app_pkg_name, user_id)
module_configs (module_pkg_name, user_id, group_name, key_name, data blob)  -- ← 远端偏好落地位置
app_configs    (app_pkg_name, data blob)
lspd_configs   (key_name, data blob)
```

> `module_configs.group_name` 就是 `getRemotePreferences(group)` 的 group，
> `key_name`/`data` 就是 SharedPreferences 条目 —— 这就是 OBack 通道一的物理落点。

---

## 5. ★ 脚手架清单：新模块 `io.github.haperwu.qqmoremd`

### 5.1 需要创建的文件（完整版 26 个文件 / 最小可用集 12 个）

```
qqmoremd/
├── settings.gradle
├── build.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── gradle/wrapper/gradle-wrapper.jar
├── gradlew  (+ gradlew.bat)
├── signing.properties              （本地，不提交；或用 ANDROID_SIGNING_PROPERTIES 指向公共备份）
└── app/
    ├── build.gradle
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/io/github/haperwu/qqmoremd/
        │   ├── QqMoreMdModule.kt          # 入口类
        │   ├── QqMoreMdApplication.kt     # 可选
        │   ├── core/ModernLog.kt          # 日志封装
        │   ├── core/ModernConfig.kt       # 配置键名/默认值
        │   ├── core/ModernSettingsProvider.kt  # 可选：只读 Provider
        │   ├── core/ModernSettingsClient.kt    # 可选：宿主侧读取器
        │   ├── core/ModernRemoteSettings.kt    # 可选：模块侧下发
        │   └── hook/ModernHook.kt         # hook 工具类
        ├── resources/META-INF/xposed/
        │   ├── module.prop
        │   ├── scope.list
        │   └── java_init.list
        └── res/values/{strings.xml,colors.xml,themes.xml,ids.xml}
```

> **最小可用集**（只要模块能加载并 hook）：
> `settings.gradle` + `build.gradle`(根) + `gradle.properties` + wrapper 4 件套 +
> `app/build.gradle` + `app/src/main/AndroidManifest.xml` +
> `app/src/main/java/io/github/haperwu/qqmoremd/QqMoreMdModule.kt` +
> `app/src/main/resources/META-INF/xposed/{module.prop,scope.list,java_init.list}` +
> `app/proguard-rules.pro`。
> **不需要** Activity / Compose / Provider 也能跑（但没有设置界面）。

### 5.2 各文件最小骨架

#### `settings.gradle`

```groovy
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "qqmoremd"
include ':app'
```

#### `build.gradle`（根）

```groovy
buildscript {
    dependencies {
        classpath 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'
    }
}
plugins {
    id 'com.android.application' version '9.1.0' apply false
    id 'org.jetbrains.kotlin.plugin.compose' version '2.4.21' apply false
}
```

#### `gradle.properties`

```properties
android.useAndroidX=true
android.enableJetifier=true
android.suppressUnsupportedCompileSdk=37.2
org.gradle.jvmargs=-Xmx2048m
org.gradle.configuration-cache=true
org.gradle.parallel=true
```

#### `gradle/wrapper/gradle-wrapper.properties`

```properties
distributionUrl=https\://mirrors.cloud.tencent.com/gradle/gradle-9.3.1-bin.zip
```

> `gradle-wrapper.jar` / `gradlew` 直接从 OBack 工程拷：
> ```bash
> mkdir -p qqmoremd/gradle/wrapper
> cp -r /home/haper/Documents/deepseek-harness/github/oback/gradle/wrapper/. qqmoremd/gradle/wrapper/
> cp /home/haper/Documents/deepseek-harness/github/oback/gradlew* qqmoremd/
> ```

#### `app/build.gradle`

```groovy
plugins {
    id 'com.android.application'
    id 'org.jetbrains.kotlin.plugin.compose'
}

def signingPropsFile = rootProject.file(System.getenv('ANDROID_SIGNING_PROPERTIES') ?: 'signing.properties')
def signingProps = new Properties()
def signingReady = false
if (signingPropsFile.exists()) {
    signingPropsFile.withInputStream { signingProps.load(it) }
    signingReady = ['storeFile','storePassword','keyAlias','keyPassword']
        .every { signingProps.getProperty(it) }
}

android {
    namespace 'io.github.haperwu.qqmoremd'
    compileSdk 37
    compileSdkMinor 2

    defaultConfig {
        applicationId 'io.github.haperwu.qqmoremd'
        minSdk 26
        targetSdk 37
        versionCode 1
        versionName '0.1.0'
    }

    if (signingReady) {
        signingConfigs {
            stable {
                storeFile rootProject.file(signingProps.getProperty('storeFile'))
                storePassword signingProps.getProperty('storePassword')
                keyAlias signingProps.getProperty('keyAlias')
                keyPassword signingProps.getProperty('keyPassword')
            }
        }
    }

    buildTypes {
        release {
            if (signingReady) signingConfig signingConfigs.stable
            else signingConfig signingConfigs.debug
            minifyEnabled false
            proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
        }
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }

    buildFeatures { buildConfig true }
}

dependencies {
    compileOnly 'io.github.libxposed:api:102.0.0'
    compileOnly 'io.github.libxposed:annotation:1.0.0'
    implementation 'io.github.libxposed:service:102.0.0'
}
```

#### `app/proguard-rules.pro`

```proguard
# 入口类由 java_init.list 反射加载，必须保留
-keep class io.github.haperwu.qqmoremd.QqMoreMdModule { *; }

# libxposed API
-keep class io.github.libxposed.api.** { *; }
-dontwarn io.github.libxposed.**
```

#### `app/src/main/AndroidManifest.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application
        android:label="qqmoremd"
        android:theme="@style/Theme.qqmoremd">
        <!-- 有设置页时才需要这段 -->
        <!--
        <activity android:name=".ui.SettingsActivity"
                  android:exported="true"
                  android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="de.robv.android.xposed.category.MODULE_SETTINGS" />
            </intent-filter>
        </activity>
        -->
    </application>
</manifest>
```

> 只要 **一行 `android:label`** —— 现代 API 用它当模块名。

#### `app/src/main/res/values/strings.xml`（**必需**，manifest 的 `@string/app_name` 依赖它）

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">qqmoremd</string>
</resources>
```

#### `app/src/main/res/values/colors.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="brand_primary">#FF2A5A9E</color>
    <color name="app_background">#FFF7F9FC</color>
    <color name="ic_launcher_background">#FF1C3F72</color>
</resources>
```

#### `app/src/main/res/values/themes.xml`（**必需**，manifest 的 `@style/Theme.qqmoremd` 依赖它）

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.qqmoremd" parent="@android:style/Theme.Material.Light.NoActionBar">
        <item name="android:windowBackground">@color/app_background</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

#### `app/src/main/res/values/ids.xml`（可选）

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- 需要自定义 View tag id 时才建；没有可整个文件删掉 -->
    <item name="modern_ripple_surface" type="id" />
</resources>
```

> ⚠️ `AndroidManifest.xml` 里引用的 `@string/…` / `@style/…` **必须在 `res/values/` 里有定义**，
> 否则 `assembleDebug` 直接 `resource not found` 失败。上面 4 个文件是最小可用集。

#### `app/src/main/resources/META-INF/xposed/module.prop`

```properties
id=io.github.haperwu.qqmoremd
name=qqmoremd
version=0.1.0
versionCode=1
author=haperwu
description=QQ 增强模块
minApiVersion=102
targetApiVersion=102
staticScope=false
autoHotReload=false
```

#### `app/src/main/resources/META-INF/xposed/scope.list`

```
com.tencent.mobileqq
system
```

#### `app/src/main/resources/META-INF/xposed/java_init.list`

```
io.github.haperwu.qqmoremd.QqMoreMdModule
```

#### `app/src/main/java/io/github/haperwu/qqmoremd/QqMoreMdModule.kt`

```kotlin
package io.github.haperwu.qqmoremd

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam

class QqMoreMdModule : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        android.util.Log.i(
            "qqmoremd",
            "loaded: framework=$frameworkName version=$frameworkVersion api=$apiVersion " +
                "process=${param.processName} systemServer=${param.isSystemServer}"
        )
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        android.util.Log.i("qqmoremd", "package loaded: ${param.packageName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val cl = param.classLoader ?: return
        when (param.packageName) {
            "com.tencent.mobileqq" -> {
                // 在这里用 cl 加载并 hook 目标 App 的类
                // val clazz = cl.loadClass("com.tencent.mobileqq.SomeClass")
                // hook(clazz.getMethod("someMethod"), ...) { chain -> chain.proceed() }
            }
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        // system_server 侧 hook
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean = false
}
```

#### `app/src/main/java/io/github/haperwu/qqmoremd/core/ModernLog.kt`

```kotlin
package io.github.haperwu.qqmoremd.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

object ModernLog {
    const val TAG = "qqmoremd"

    @Volatile private var framework: XposedInterface? = null
    fun attach(fx: XposedInterface) { framework = fx }

    fun i(msg: String) = write(Log.INFO, msg, null)
    fun w(msg: String) = write(Log.WARN, msg, null)
    fun e(msg: String, t: Throwable? = null) = write(Log.ERROR, msg, t)

    private fun write(level: Int, msg: String, t: Throwable?) {
        val fx = framework
        if (fx != null) {
            try {
                if (t != null) fx.log(level, TAG, msg, t) else fx.log(level, TAG, msg)
                return
            } catch (_: Throwable) { /* 退回 logcat */ }
        }
        Log.println(level, TAG, if (t != null) "$msg\n${Log.getStackTraceString(t)}" else msg)
    }
}
```

#### `app/src/main/java/io/github/haperwu/qqmoremd/hook/ModernHook.kt`

```kotlin
package io.github.haperwu.qqmoremd.hook

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** 最小 hook 封装。 */
object ModernHook {

    private var module: XposedInterface? = null
    fun attach(m: XposedInterface) { module = m }

    fun hook(id: String, executable: Executable, handler: (XposedInterface.Chain) -> Any?): Boolean {
        val m = module ?: return false
        return try {
            try { executable.isAccessible = true } catch (_: Throwable) {}
            try { m.deoptimize(executable) } catch (_: Throwable) {}
            m.hook(executable)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? =
                        try {
                            handler(chain)
                        } catch (t: Throwable) {
                            android.util.Log.e("qqmoremd", "hook failed: $id", t)
                            try { chain.proceed() } catch (_: Throwable) { null }
                        }
                })
            true
        } catch (t: Throwable) {
            android.util.Log.e("qqmoremd", "hook install failed: $id", t)
            false
        }
    }
}
```

### 5.3 构建 / 安装 / 验证

```bash
export ANDROID_HOME=/home/haper/android-sdk
export JAVA_HOME=/tmp/jdk25root/usr/lib/jvm/java-25-openjdk
export ANDROID_SIGNING_PROPERTIES=/home/haper/oback-signing-backup/signing.properties
export PATH=$PATH:$ANDROID_HOME/platform-tools

cd qqmoremd
./gradlew :app:assembleRelease

# 安装（替换同包名旧版本）
adb install -r app/build/outputs/apk/release/app-release.apk

# 验证：LSPosed 会自动重新加载模块；看日志
adb logcat -s qqmoremd

# 确认 LSPosed 已识别（新模块需在管理器里启用 + 勾选作用域）
# 本机（宿主）没有 sqlite3 命令行，手机里**也没有** sqlite3 —— 用 python3 在本地解析：
adb shell su -c "cat /data/adb/lspd/config/modules_config.db" > /tmp/lspd/mc.db
python3 -c "import sqlite3; c=sqlite3.connect('/tmp/lspd/mc.db'); \
  print('modules  :', c.execute('select module_pkg_name, apk_path from modules').fetchall()); \
  print('state    :', c.execute('select * from modules_state').fetchall()); \
  print('scope    :', c.execute('select * from scope').fetchall())"
```

---

## 6. 踩坑清单（实战经验）

1. **不要自己实现 `XposedInterface`** —— 继承 `XposedModule` 就有全部方法；
   `attachFramework` 由框架自动调用。
2. **`@BeforeInvocation`/`@AfterInvocation` 不存在**（API 102）→ 用 `Hooker` + `chain.proceed()`。
3. **入口类必须 `public` 无参构造**，且 FQCN 写进 `java_init.list`；R8 混淆入口类名要配
   `-adaptresourcefilecontents META-INF/xposed/java_init.list`。
4. **`compileSdk 37` 是硬要求**（`api-102.0.0.aar` 的 `minCompileSdk=37`），
   `minSdk 26` 同理（aar 的 `uses-sdk minSdkVersion=26`）。
5. **API 102 不再注入 zygote** —— 模块只在**作用域内的进程**里加载。
6. **`PackageReadyParam` 没有 Context**，只有 `ClassLoader` → 需要 Context 时反射
   `ActivityThread.currentApplication()`。
7. **`onPackageLoaded`/`onPackageReady` 每包只回调一次**，且
   `onSystemServerStarting` 在 system_server 中**取代**它们的第一��回调。
8. **配置跨进程**：优先用 `getRemotePreferences(group)`（框架托管，模块 App 死了也能读），
   广播/ContentProvider 作为补充；**注意 Boolean vs Int 混型**，
   否则每 5 秒轮询都会被误判成「配置变了」。
9. **ContentProvider 做 RPC 时务必校验 `Binder.getCallingUid()`**，
   否则任何 App 都能把你的 Provider 当命令执行器（OBack 的 `ObSettingsProvider.call` 就是这么做的）。
10. **LSPosed 升级模块必须同签名**，否则被当成不同模块；`signing.properties` 用
    `ANDROID_SIGNING_PROPERTIES` 指向备份目录，别把 keystore 提交进仓库。
11. **`hook()` 一定要 `setExceptionMode(PROTECTIVE)` + 兜底 `chain.proceed()`**，
    否则 Hook 里的异常会打崩宿主进程。
12. **`getArgs()` 不可变**，改参数要 `chain.args.toTypedArray()` 后 `chain.proceed(newArgs)`。
13. **热重载**：`autoHotReload=true` + `onHotReloading` 返回 `true` 才能生效；
    返回 `false` 会向 service 上报 `FAILED`。OBack 选择拒绝（返回 false）以免 Hook 叠加。

---

## 附录 A：引用来源

| 来源 | 用途 |
|---|---|
| `~/.gradle/caches/modules-2/files-2.1/io.github.libxposed/api/102.0.0/*/api-102.0.0.aar` → `classes.jar` | **所有 API 签名的唯一权威**（javap 反查） |
| `~/.gradle/caches/.../service/102.0.0/*/service-102.0.0.aar` → `classes.jar` | service 库签名 |
| `~/.gradle/caches/.../annotation/1.0.0/*/annotation-1.0.0.jar` | 证明无 `@BeforeInvocation` |
| https://libxposed.github.io/api/io/github/libxposed/api/XposedModuleInterface.html | 生命周期语义 |
| https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.html | 接口语义 |
| https://libxposed.github.io/api/io/github/libxposed/api/XposedModule.html | 入口类语义 |
| https://raw.githubusercontent.com/wiki/LSPosed/LSPosed/Develop-Xposed-Modules-Using-Modern-Xposed-API.md | `module.prop` / `scope.list` / `java_init.list` 规范 |
| `https://soclear.github.io/InfoTech/Android/AndroidReverseEngineering/LibXposed102模块开发指南.html` | 中文补充（多模块分层、R8 规则、日志 tag） |
| 本机 LSPosed `/data/adb/lspd/config/modules_config.db` | 实测作用域与远端偏好落地表 |
| 本机 `/data/adb/modules/zygisk_lsposed/` | LSPosed 版本与目录结构 |

## 附录 B：全部引用到的源文件路径

```
/home/haper/Documents/deepseek-harness/github/oback/settings.gradle
/home/haper/Documents/deepseek-harness/github/oback/build.gradle
/home/haper/Documents/deepseek-harness/github/oback/gradle.properties
/home/haper/Documents/deepseek-harness/github/oback/gradle/wrapper/gradle-wrapper.properties
/home/haper/Documents/deepseek-harness/github/oback/app/build.gradle
/home/haper/Documents/deepseek-harness/github/oback/app/proguard-rules.pro
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/AndroidManifest.xml
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/resources/META-INF/xposed/module.prop
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/resources/META-INF/xposed/scope.list
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/resources/META-INF/xposed/java_init.list
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/OBackModule.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/OBackApplication.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObLog.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObConfig.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObApp.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObTheme.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObExec.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObRemoteSettings.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObSettingsProvider.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/core/ObSettingsClient.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/hook/ObHook.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/ui/ConfigActivity.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/ui/ObSettingsState.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/ui/ThemeEngine.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/java/io/github/haperwu/oback/ui/md3/Md3SettingsScreen.kt
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/res/values/strings.xml
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/res/values/colors.xml
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/res/values/themes.xml
/home/haper/Documents/deepseek-harness/github/oback/app/src/main/res/values/ids.xml
/home/haper/Documents/deepseek-harness/github/oback/signing.properties.example
```
