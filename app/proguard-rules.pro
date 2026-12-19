# Keep Hilt generated classes and metadata intact.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }

# Keep FFmpegKit native JNI bridge classes intact in release builds.
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class com.arthenica.smartexception.** { *; }

# Keep BitDock domain models that may be persisted or inspected.
-keep class com.bitdock.app.domain.model.** { *; }
