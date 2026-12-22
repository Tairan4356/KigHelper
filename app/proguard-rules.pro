# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# 保持数据模型类不被混淆
-keep class com.ziegler.kighelper.data.** { *; }

# Gson 相关的通用混淆规则
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.** { *; }

# sherpa-onnx JNI 会按 Java/Kotlin 字段名读取 OfflineTtsConfig 等配置对象，
# 并通过 GetMethodID 按精确签名 invoke([F)Ljava/lang/Integer; 调用流式音频回调。
# release 混淆如果改名这些字段或方法，native 层会拿到 null 并直接 abort。
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
-keep class com.ziegler.kighelper.utils.SherpaAudioChunkCallback {
    public java.lang.Integer invoke(float[]);
}

# ONNX Runtime Java 层同样包含 JNI 入口，保守 keep 以避免 release-only native 绑定问题。
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

-keepclasseswithmembernames class * {
    native <methods>;
}

# ML Kit / Firebase Components 通过反射实例化 ComponentRegistrar，必须保留无参构造。
# 缺少该规则时，release 包会在 ComponentDiscovery 中抛 NoSuchMethodException，
# 导致 BarcodeScanner 组件未注册，首次扫码时报 null object reference。
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}

# Keep Glance AppWidget ActionCallback implementations to avoid issues with reflection.
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# Keep Glance AppWidget classes to avoid issues with reflection.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget {
    *;
}