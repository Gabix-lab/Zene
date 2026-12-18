-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

-keep class android.provider.MediaStore { *; }
-keep class android.provider.MediaStore$Audio { *; }
-keep class android.provider.MediaStore$Audio$Media { *; }

-keep class me.Gabix.zene.AudioItem { *; }
-keep class me.Gabix.zene.AudioRepository { *; }

# A JNI a pontos osztály- és metódusnevekre hivatkozik (me.Gabix.zene.RustCore).
-keep class me.Gabix.zene.RustCore { *; }
-keepclasseswithmembernames class me.Gabix.zene.RustCore { native <methods>; }
