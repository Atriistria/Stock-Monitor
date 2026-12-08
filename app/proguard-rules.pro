# StockMonitor ProGuard / R8 规则
# ------------------------------------------------------------------
# Room 2.8 / Ktor 3.1 / Navigation 2.8 / kotlinx.serialization 1.8 /
# Coroutines 1.10 均已内置面向 R8 Full Mode 的精准 consumer rules：
# - kotlinx-serialization-r8.pro 已自动按 @Serializable 保留 Companion / INSTANCE / serializer() / descriptor
# - ktor.pro 已自动保留 HttpClientEngineContainer 与 volatile 字段
# - room-runtime 已自动保留 RoomDatabase 构造函数
# - navigation-common 已自动保留 NavArgs / Navigator
#
# 因此无需任何整包 `-keep class ...** { *; }` 规则，放开 R8 死代码裁剪、内联优化与混淆。
# ------------------------------------------------------------------

# Ktor / OkHttp / SLF4J 在 JVM 侧的可选依赖（Android 运行时不可达分支）
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
