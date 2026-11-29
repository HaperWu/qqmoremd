# libxposed 模块入口：框架按 java_init.list 里的类名反射实例化，不能被混淆/裁剪。
-keep class io.github.haperwu.modernqq.ModernQQModule { *; }
-keep class io.github.libxposed.api.** { *; }
-keep class io.github.libxposed.service.** { *; }
-dontwarn io.github.libxposed.**
