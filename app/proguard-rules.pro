# ProGuard and R8 rules for Filenest

# Keep Line Numbers and Attributes for debugging & stack traces
-keepattributes Signature,AnnotationDefault,EnclosingMethod,InnerClasses,SourceFile,LineNumberTable

# AndroidX WorkManager, Room Database, and Startup (fixes "Failed to create an instance of androidx.work.impl.WorkDatabase")
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.** { *; }
-keep class androidx.work.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.room.** { *; }
-keep class androidx.startup.** { *; }
-dontwarn androidx.work.**
-dontwarn androidx.room.**
-dontwarn androidx.startup.**

# AndroidX Core, Lifecycle, SavedState
-keep class androidx.lifecycle.** { *; }
-dontwarn androidx.lifecycle.**

# Google Mobile Ads / AdMob SDK
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.ads.**
-keep class com.google.ads.** { *; }
-dontwarn com.google.ads.**

# Google Play Services & Firebase
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# App Data Models, Enums, and Serialization Classes
-keep class me.uq.filenest.SpecialDay { *; }
-keep class me.uq.filenest.BetaUser { *; }
-keep class me.uq.filenest.PdfInfo { *; }
-keep class me.uq.filenest.Country { *; }
-keep class me.uq.filenest.MediaItem { *; }
-keep class me.uq.filenest.UserRegion { *; }
-keep class me.uq.filenest.SortBy { *; }
-keep class me.uq.filenest.PermissionStep { *; }
-keep class me.uq.filenest.BetaVerificationResult** { *; }
-keepclassmembers enum me.uq.filenest.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public **[] values();
    public ** valueOf(java.lang.String);
}

# Keep Native methods and resource IDs
-keepclassmembers class * {
    native <methods>;
}
-keepclassmembers class **.R$* {
    public static <fields>;
}

# iTextG
-dontwarn com.itextpdf.**
-keep class com.itextpdf.** { *; }

# PdfiumAndroid - Native JNI entry points
-keep class com.shockwave.pdfium.** { *; }
-keep class io.github.oothp.pdfium.** { *; }
-dontwarn com.shockwave.pdfium.**
-dontwarn io.github.oothp.pdfium.**

# Android Framework PdfRenderer / PdfDocument
-keep class android.graphics.pdf.PdfRenderer { *; }
-keep class android.graphics.pdf.PdfDocument { *; }

# OkHttp and Okio
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn javax.annotation.**

# Glide
-keep public class * extends com.bumptech.glide.module.AppGlideModule
-keep public class * extends com.bumptech.glide.module.LibraryGlideModule
-keep class com.bumptech.glide.GeneratedAppGlideModuleImpl
-keep @com.bumptech.glide.annotation.GlideModule class *

# Android Image Cropper
-dontwarn com.canhub.cropper.**
-keep class com.canhub.cropper.** { *; }

# ML Kit Barcode Scanning
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# CameraX
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# Kotlin Coroutines
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# WebView Javascript Interfaces
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
