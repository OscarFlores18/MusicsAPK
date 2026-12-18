
# ML Kit (traducción de letras) arma sus piezas por reflexión: sin esto, el APK final las borra y se cierra.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
