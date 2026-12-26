-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
	public static void check*(...);
	public static void throw*(...);
}

-assumenosideeffects class java.util.Objects{
    ** requireNonNull(...);
}

-keepnames class moe.shizuku.api.BinderContainer
# Daphne: the Stellar client library unparcels this by name
-keepnames class com.stellar.api.BinderContainer
-keep class com.rosan.dhizuku.** { *; }
# Daphne: Dhizuku-SERVER_API pulls in com.rosan.app_process, which reaches the hidden
# android.app.LoadedApk by reflection/linkage at runtime (present on every device).
-dontwarn android.app.LoadedApk
-keep class com.rosan.app_process.** { *; }
# Daphne: Stellar binder interfaces are matched by descriptor; keep them readable for clients/debugging.
-keep class com.stellar.server.** { *; }
-keep class moe.daphne.stellar.** { *; }

# The manager reads hidden-compat's binders by name on Android 17, so the class and its
# fields must keep their names. SystemServiceBinder.get() is called by name as well.
-keep class rikka.hidden.compat.Services { *; }
-keepclassmembers class rikka.hidden.compat.util.SystemServiceBinder {
    public *** get();
}

# Missing class android.app.IProcessObserver$Stub
# Missing class android.app.IUidObserver$Stub
-keepclassmembers class rikka.hidden.compat.adapter.ProcessObserverAdapter {
    <methods>;
}

-keepclassmembers class rikka.hidden.compat.adapter.UidObserverAdapter {
    <methods>;
}

# Entrance of Shizuku service
-keep class rikka.shizuku.server.ShizukuService {
    public static void main(java.lang.String[]);
}

# Entrance of user service starter
-keep class moe.shizuku.starter.ServiceStarter {
    public static void main(java.lang.String[]);
}

# Entrance of shell
-keep class moe.shizuku.manager.shell.Shell {
    public static void main(java.lang.String[], java.lang.String, android.os.IBinder, android.os.Handler);
}

-assumenosideeffects class android.util.Log {
    public static *** d(...);
}

-assumenosideeffects class moe.shizuku.manager.utils.Logger {
    public *** d(...);
}

#noinspection ShrinkerUnresolvedReference
-assumenosideeffects class rikka.shizuku.server.util.Logger {
    public *** d(...);
}

# com.reandroid.ARSCLIB implements android/xmlpull stubs which R8 tries to strip, causing crashes on release builds
# https://github.com/REAndroid/ARSCLib/issues/95
-keep public interface android.util.AttributeSet { *; }
-keep public interface android.content.res.XmlResourceParser { *; }
-keep public interface org.xmlpull.v1.** { *; }

# An enum that travels through a Parcel or a Bundle is read back by reflective lookup of its
# values(), and R8 removes that method when nothing in the code calls it directly - the read then
# throws NoSuchMethodException on whatever thread is restoring the state, which for a View is
# onAttachedToWindow and therefore a fatal crash in the app. Reported from an Oppo Reno on
# Android 16 as "java.lang.NoSuchMethodException: <enum>.values []" inside Enum.enumValues, with
# the app itself repackaged into rikka.shizuku by the rule below, which is why the class in the
# trace looks like part of the library.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# A module's WebUI reaches this app through methods the WebView finds by reflection, and it only
# exposes the ones carrying @JavascriptInterface - methods nothing in this app calls, so the
# shrinker is free to remove or rename them. Release builds shipped a hollow window.Shizuku
# (Object.getOwnPropertyNames answered []) while debug builds worked, because the release block
# names only this file and so never applied the default proguard-android-optimize.txt rule that
# keeps these members. The annotation is read at runtime to decide what a page may call, so it
# has to survive next to them.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-keepattributes *Annotation*

-allowaccessmodification
-repackageclasses rikka.shizuku
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**

# Daphne 1.0.1 – FPA patcher (apkzlib, AXML, apksig) and the FPA bridge AIDL
-keep class fun.fpa.** { *; }
-keep class com.android.tools.build.apkzlib.** { *; }
-keep class fpa.remote.** { *; }
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**
-dontwarn afu.org.checkerframework.**

# Daphne 1.0.2 – reflective / name-bound paths found in 1.0.1 release builds
# (1) ARSCLib bundles its own copy of the org.xmlpull.v1 API. R8 repackaged that copy into
#     rikka.shizuku.* (XmlPullParserException -> rikka.shizuku.kc1), so the app's renamed
#     XmlPullParserFactory was used instead of the framework one and FPA's AXMLEncoder failed with
#     "Invalid parser class list ... rikka.shizuku.Ku has no zero argument constructor". Keeping the
#     names lets the framework classes (boot class path, loaded first) win again.
-keep class org.xmlpull.v1.** { *; }
-keep class org.kxml2.** { *; }
-dontwarn org.xmlpull.v1.**
# (2) FPA's AXML chunks instantiate their header classes from the generic superclass
#     (getGenericSuperclass / getActualTypeArguments) and inner-class constructors by reflection.
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions
-keep class fun.fpa.** { *; }
-keepclassmembers class fun.fpa.** { <init>(...); }
# (3) Priv / ShizukuShell / SettingsHelper / ShellSession reach the private Shizuku#newProcess by
#     name. 1.0.1 shipped with it renamed away, so every privileged shell command from the app
#     process returned null ("请先启动 Daphne 服务" while the service ran).
#     -keepclassmembers was not enough: it only applies to classes that are instantiated, and
#     Shizuku is all static, so the method was still removed. -keep keeps it (and the class name).
-keep class rikka.shizuku.Shizuku {
    private static *** newProcess(...);
}
# (4) libxposed service interface: modules match the descriptor; keep it readable.
-keep class io.github.libxposed.service.** { *; }
# (5) Device-admin receiver and keep-alive service are referenced from the manifest only.
-keep class moe.shizuku.manager.daphne.dhizuku.** { *; }
-keep class moe.shizuku.manager.daphne.owner.** { *; }

# Daphne 1.0.3 – apksig's ASN.1 encoder (V1 signature block, PKCS#7) walks @Asn1Class/@Asn1Field
# annotated fields by reflection and instantiates classes by no-arg constructors. 1.0.2 shrank and
# renamed them, so FPA's "生成目标 APK" failed with "Failed to encode signature block".
# Keep the signing/ASN.1/resource libraries whole.
-keep class com.android.apksig.** { *; }
-keep @interface com.android.apksig.internal.asn1.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.reandroid.** { *; }
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-dontwarn org.bouncycastle.**

# Daphne 1.0.4
# (1) Started by name through app_process from the root server ("shell" per-UID policy).
-keep class moe.daphne.server.DropUid {
    public static void main(java.lang.String[]);
}
# (2) Server config is read/written by Gson; the new scope / UID-policy fields must keep their names.
-keepclassmembers class rikka.shizuku.server.ShizukuConfig {
    @com.google.gson.annotations.SerializedName <fields>;
}
