# ============================================================
# 留白 (MPfor200) ProGuard / R8 规则
# 注意：当前 release 的 minifyEnabled = false，本文件暂不生效；
#       一旦开启混淆，下面这些规则是必须的。
# ============================================================

# ---- Retrofit ----
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# ---- Moshi（反射版 KotlinJsonAdapterFactory 需要保留数据类）----
-keep class com.example.mpfor200.server.** { *; }
-keepclassmembers class com.example.mpfor200.server.** { *; }
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlin.Metadata { public <methods>; }
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**

# ---- 高德地图 ----
-keep class com.amap.api.** { *; }
-keep class com.autonavi.** { *; }
-dontwarn com.amap.api.**
# 下面两类是高德 SDK 自身字节码里引用了、但没有随包发布的类。
# R8 开启后必然会报 Missing classes，必须 dontwarn 掉。
# （来源：开启混淆后 AGP 自动生成的 missing_rules.txt）
-dontwarn com.amap.ams.gnss.GnssSoftLocator
-dontwarn net.jafama.FastMath
-dontwarn com.autonavi.aps.**
-dontwarn com.amap.location.**

# ---- 液态玻璃库 ----
-keep class com.qmdeve.liquidglass.** { *; }

# ---- 协程 ----
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# ---- 保留行号，崩溃栈可读 ----
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile