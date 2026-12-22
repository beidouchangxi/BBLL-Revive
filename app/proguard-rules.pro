# Keep generic signatures, annotations, and Kotlin metadata for Retrofit, Gson, Koin
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Gson & Protobuf models
-keep class com.xx.blbl.model.** { *; }
-keep class com.xx.blbl.network.response.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

# Retrofit service interface
-keep interface com.xx.blbl.network.ApiService { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Custom Views & fix bridges inflated from XML
-keep class com.xx.blbl.ui.view.** { *; }
-keep class com.xx.blbl.fix.** { *; }

# AkDanmaku ECS uses reflection for systems/components
-keep class com.kuaishou.akdanmaku.** { *; }

# EventBus
-keepattributes *Annotation*
-keepclassmembers class * {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }

# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule { <init>(...); }

# Koin
-keep class org.koin.** { *; }
-dontwarn org.koin.**

# Suppress benign third-party R8 warnings
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn sun.misc.Unsafe
