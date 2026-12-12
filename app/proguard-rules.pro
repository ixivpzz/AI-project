# ==============================================================================
# AI 日记本（AiDiary）Release R8 / ProGuard 混淆与压缩规则
# 配合 app/build.gradle.kts 中的 proguard-android-optimize.txt 使用
# ==============================================================================

# ------------------------------------------------------------------------------
# 1. 通用注解与泛型元数据（kotlinx.serialization / Room / Compose 依赖）
# ------------------------------------------------------------------------------
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# ------------------------------------------------------------------------------
# 2. 堆栈文件名与行号（默认关闭，绝不暴露敏感日志与源码路径）
# 本应用不集成任何崩溃上报 SDK；仅在本地脱敏排查 Release 问题时可按需取消注释：
# -keepattributes SourceFile,LineNumberTable
# -renamesourcefileattribute SourceFile
# ------------------------------------------------------------------------------

# ------------------------------------------------------------------------------
# 3. 隐私红线：移除 Release 包中 android.util.Log 的 debug / verbose 调用
# SafeLog 已在源码层对文本脱敏，此处在 R8 优化阶段进一步移除 Log.v / Log.d / isLoggable
# ------------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}

# ------------------------------------------------------------------------------
# 4. kotlinx.serialization（@Serializable、$$serializer、Companion、KSerializer）
# ------------------------------------------------------------------------------
-keep class kotlinx.serialization.Serializable { *; }
-keep class kotlinx.serialization.SerialName { *; }
-keep class kotlinx.serialization.KSerializer { *; }

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class **
-keep class <1>$$serializer { *; }

-keep,includedescriptorclasses class io.github.ixivpzz.aidiary.**$$serializer { *; }
-keepclassmembers class io.github.ixivpzz.aidiary.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.ixivpzz.aidiary.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# 5. Room（Entity、DAO、RoomDatabase 及其 KSP 生成实现类）
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class io.github.ixivpzz.aidiary.data.local.AppDatabase* { *; }
-keep class io.github.ixivpzz.aidiary.data.local.dao.* { *; }
-keep class io.github.ixivpzz.aidiary.data.local.entity.* { *; }
-dontwarn androidx.room.paging.**

# ------------------------------------------------------------------------------
# 6. SQLCipher（net.zetetic:sqlcipher-android）与 AndroidX SQLite（保护 JNI 原生方法）
# ------------------------------------------------------------------------------
-keep class net.zetetic.** { *; }
-keepclassmembers class net.zetetic.** { *; }
-keep class androidx.sqlite.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn net.zetetic.**

# ------------------------------------------------------------------------------
# 7. OkHttp / Okio / Kotlin Coroutines 安全规则
# ------------------------------------------------------------------------------
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn okhttp3.internal.platform.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.flow.**
-dontwarn sun.misc.Unsafe

# ------------------------------------------------------------------------------
# 8. ML Kit 中文文字识别（端侧 OCR）
# ------------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-keepclassmembers class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.datatransport.**

# ------------------------------------------------------------------------------
# 9. WorkManager（保护 ScanAndOcrWorker 反射构造器）
# ------------------------------------------------------------------------------
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
