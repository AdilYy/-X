# libxposed 由宿主运行时提供（compileOnly），R8 只做引用检查。
-dontwarn io.github.libxposed.api.**

# 入口类名写死在 META-INF/xposed/java_init.list，必须保留原名与成员。
-keep,allowoptimization class com.x.XModule { *; }

# DexKit 的 JNI 保留规则由 AAR 提供。

-dontwarn com.materialkolor.**
