# ProGuard / R8 rules for Emre File Explorer Release Builds

-keepattributes *Annotation*,JavascriptInterface,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# WorkManager, Room (AGP 9 R8 strict full mode), App Startup, Lifecycle ViewModel
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>();
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}
-keep class * implements androidx.startup.Initializer {
    <init>();
}
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keep class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# Coil, OkHttp3, Okio, Jsoup
-dontwarn coil.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# File Explorer background foreground service
-keep class com.amresalehin.emrex.files.explorer.FileTransferService {
    public <init>();
}

# Bundled Rclone librclone JNI bridge & foreground service
-keep class com.amresalehin.emrex.files.rclone.RcloneNativeBridge {
    native <methods>;
    *;
}
-keep class com.amresalehin.emrex.files.rclone.RcloneTransferService {
    public <init>();
}

# LibVLC JNI bindings
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**
