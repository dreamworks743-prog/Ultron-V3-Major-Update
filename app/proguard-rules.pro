# ---- Kotlinx Serialization ----
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisible*Annotations, AnnotationDefault
-dontnote kotlinx.serialization.**

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep every @Serializable model in the app and its generated serializer.
-if @kotlinx.serialization.Serializable class com.ultron.assistant.**
-keepclassmembers class com.ultron.assistant.** {
    static <1>$Companion Companion;
    static **$* *;
}
-keepclassmembers class com.ultron.assistant.**$* {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.ultron.assistant.**$$serializer { *; }

# ---- Ktor / OkHttp ----
-dontwarn org.slf4j.**
-dontwarn io.ktor.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepclassmembers class io.ktor.** { volatile <fields>; }

# ---- Room ----
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# ---- Hilt / Dagger ----
-dontwarn com.google.errorprone.annotations.**

# ---- WorkManager workers constructed by name ----
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# ---- Keep enum valueOf used by serialization ----
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- Crash readability ----
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
