# Add project specific ProGuard rules here.
# Keep JavaScript interface methods used by WebView automation
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Room entities and DAOs
-keep class com.fbflow.app.data.*Entity { *; }
-keep interface com.fbflow.app.data.*Dao { *; }

# Keep source file and line numbers for readable crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
