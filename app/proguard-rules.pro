# StockMonitor ProGuard / R8 保留规则
# 支持打 Release / minified 包来测试生产级 Compose 流畅度

# 保留领域模型、路由与 kotlinx.serialization 生成的序列化器
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlinx.serialization.json.** { *; }
-keep class com.atride.asm.core.navigation.** { *; }
-keep class com.atride.asm.core.model.** { *; }
-keep class com.atride.asm.core.indicator.** { *; }
-keep class com.atride.asm.core.network.** { *; }
-keep class com.atride.asm.data.ai.** { *; }
-keep class com.atride.asm.data.decision.** { *; }
-keep class com.atride.asm.data.local.db.** { *; }
-keep,includedescriptorclasses class com.atride.asm.**$$serializer { *; }

# Ktor / OkHttp
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
-keep class io.ktor.** { *; }
