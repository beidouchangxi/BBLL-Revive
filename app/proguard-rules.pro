# Keep generic signatures, annotations, and Kotlin metadata for Retrofit, Gson, Koin
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Gson models
-keep class tv.bbll.revive.model.** { *; }
-keep class tv.bbll.revive.network.response.** { *; }

# Retrofit service interface
-keep interface tv.bbll.revive.network.ApiService { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Custom Views & fix bridges inflated from XML
-keep class tv.bbll.revive.ui.view.** { *; }
-keep class tv.bbll.revive.fix.** { *; }

# AkDanmaku ECS uses reflection for systems/components
-keep class com.kuaishou.akdanmaku.** { *; }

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
