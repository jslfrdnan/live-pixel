# LivePixel ProGuard / R8 rules
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

# Keep kotlinx.serialization models, companions, and generated $$serializer classes
-keep,includedescriptorclasses class com.livepixel.app.data.** { *; }
-keep,includedescriptorclasses class com.livepixel.app.pixelfx.** { *; }
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.livepixel.app.**$$serializer { *; }
-keepclassmembers class com.livepixel.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.livepixel.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Android service / receiver / activity entry points referenced by manifest
-keep class com.livepixel.app.LivePixelApp
-keep class com.livepixel.app.MainActivity
-keep class com.livepixel.app.service.LivePixelWallpaperService { *; }
-keep class com.livepixel.app.lockscreen.LockScreenActivity { *; }
-keep class com.livepixel.app.lockscreen.ScreenWakeMonitorService { *; }
-keep class com.livepixel.app.lockscreen.BootRestartReceiver { *; }

-dontwarn kotlinx.serialization.**
