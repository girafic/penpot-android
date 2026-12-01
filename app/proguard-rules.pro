# kotlinx.serialization keeps its generated serializers through its own consumer rules.
# Add rules here only for code reached by reflection (WebView JavaScript interfaces).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
