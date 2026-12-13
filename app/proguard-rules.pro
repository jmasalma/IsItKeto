# Keep domain models & Kotlin metadata intact for Moshi KotlinJsonAdapterFactory reflection
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations
-keep class kotlin.Metadata { *; }
-keep class com.example.model.** { *; }
-keepclassmembers class com.example.model.** { *; }

# Keep Room entities & DAO classes
-keep class com.example.data.local.** { *; }
