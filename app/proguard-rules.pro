# Keep domain models & Kotlin metadata intact for Moshi KotlinJsonAdapterFactory reflection
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations
-keep class kotlin.Metadata { *; }
-keep class com.example.model.** { *; }
-keepclassmembers class com.example.model.** { *; }

# Keep Room entities & DAO classes
-keep class com.example.data.local.** { *; }

# Keep ML Kit & Firebase ComponentRegistrar constructors and methods under R8 full mode
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
    java.util.List getComponents();
}
-keep class * implements com.google.android.datatransport.runtime.backends.BackendFactory {
    <init>();
}
-keep class com.google.android.gms.dynamite.descriptors.com.google.mlkit.** { *; }

# Keep OkHttp / Okio optional platform references quiet and AsyncTimeout intact under R8
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
