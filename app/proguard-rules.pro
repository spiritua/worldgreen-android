# Règles R8 de WorldGreen (release : isMinifyEnabled + isShrinkResources).
# Les bibliothèques suivantes embarquent déjà leurs propres règles (consumer rules) :
# kotlinx.serialization, Room, CameraX, Play Services (AdMob, UMP, localisation), OkHttp, androidx.webkit,
# Coil 3 (coil-compose, coil-network-okhttp). Les photos en ligne sont lues avec org.json (plateforme Android) :
# aucune classe de l'appli n'est désérialisée par réflexion, rien à garder pour elles.
# On ajoute uniquement ce qui relève du code de l'appli ou de bibliothèques sans règles complètes.

# Traces de plantage lisibles (le fichier mapping.txt permet de les décoder)
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# ---- WebView : pont JavaScript de la vue 3D (WgBridge.post) ----
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.worldgreen.app.ui.viewer3d.** { *; }

# ---- kotlinx.serialization : modèles de l'appli (fiches JSON, routes de navigation, réponses Pl@ntNet) ----
-keepclassmembers @kotlinx.serialization.Serializable class com.worldgreen.app.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.worldgreen.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.worldgreen.app.**$$serializer { *; }

# ---- Room : entités et base (le code généré y accède par nom) ----
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }

# ---- osmdroid : pas de règles fournies ----
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# ---- Rive : runtime natif (JNI), classes appelées depuis le C++ ----
-keep class app.rive.** { *; }
-dontwarn app.rive.**

# ---- OkHttp / Okio : avertissements de plateformes optionnelles ----
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- Coil 3 / Okio : avertissements de classes optionnelles (Coil fournit ses règles) ----
-dontwarn coil3.**
-dontwarn okio.**

# ---- LiteRT (org.tensorflow.lite) : classes appelées depuis le C++ ----
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
