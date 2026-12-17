# On-device AI (ML Kit GenAI Prompt -> AICore). Earlier builds kept R8 off because
# generation was reported to die silently on real devices once R8 rewrote these
# classes. Emulators have no AICore, so a break here only shows on a supported
# phone: leave the whole path untouched (no renaming, shrinking or optimizing).
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-keep interface com.google.android.gms.** { *; }
-keep class com.google.android.datatransport.** { *; }
-keep class com.google.firebase.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*

# Glance saves the widget class name on the device and looks it up after an app
# update, so the name has to stay the same from one release to the next.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget

# The help screen shows the exception class name of the last AI failure.
-keepnames class * extends java.lang.Throwable

# Readable line numbers once a crash is mapped back.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
