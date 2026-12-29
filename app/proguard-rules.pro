# Keep Room generated database & DAO implementations
-keep class com.olaph.xdm.data.XdmDatabase_Impl { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Keep enum values/valueOf used by Room converters and DataStore settings
-keepclassmembers enum com.olaph.xdm.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep WebView JS bridge methods
-keepclassmembers class com.olaph.xdm.browser.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep NewPipeExtractor, protobuf-javalite & Rhino JS engine reflection targets
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**

# OkHttp / Okio optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

# Media3 extractor/muxer
-keep class androidx.media3.extractor.** { *; }
-keep class androidx.media3.muxer.** { *; }
