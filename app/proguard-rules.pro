# Keep WebView JavaScript bridge methods if R8/minify is ever enabled
-keepclassmembers class com.salestrack.app.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
