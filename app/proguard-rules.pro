# Preserve annotated classes and members
-keepattributes *Annotation*
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-keep class sun.misc.Unsafe { *; }
-keep class com.google.gson.stream.** { *; }

# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep public class * extends com.bumptech.glide.module.AppGlideModule
-keep public enum com.bumptech.glide.load.ImageHeaderParser$** {
  **[] $VALUES;
  public *;
}

# Sora-Editor
-keep class io.github.rosemoe.** { *; }

# Guava
-dontwarn sun.misc.Unsafe

# Keep native methods
-keepclassmembers class * {
    native <methods>;
}

# Preserve essential Android classes
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Preserve custom components
-keep public class * extends android.app.Application {
    public <init>();
}
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.app.backup.BackupAgentHelper
-keep public class * extends android.preference.Preference

# Preserve source file names and line numbers for stack traces
-keepattributes SourceFile,LineNumberTable

# --- Release DEX optimization ------------------------------------------------
# Public API used by projects compiled on-device (game.zip): the generated DEX
# references these original names, so they must survive R8.
-keep public class com.lumina.engine.runtime.** {
    public protected *;
}
-keep public class com.lumina.engine.ElementDefs.** {
    public protected *;
}
-keep public class com.lumina.engine.Helpers.** {
    public protected *;
}
-keep public class com.badlogic.gdx.** {
    public protected *;
}
-keep public class net.mgsx.gltf.** {
    public protected *;
}

# Built-in behaviors are discovered and inspected by reflection (simple name,
# public fields and no-arg constructor).
-keep class com.lumina.engine.runtime.behaviors.lib.** { *; }

# Reflection metadata used by the behavior scanner and Gson.
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,AnnotationDefault
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers class com.lumina.engine.** {
    <fields>;
}
-keepclassmembers enum com.lumina.engine.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Embedded D8 (com.android.tools:r8) is used at runtime by the on-device
# compiler; keep its classes and service-loader names stable.
-keep,allowoptimization class com.android.tools.r8.** { *; }

# JNI entry points: class and native method names must stay stable.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
