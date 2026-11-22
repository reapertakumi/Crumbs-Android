# Methods the web page calls through addJavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
