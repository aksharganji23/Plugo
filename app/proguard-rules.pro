# Plugo R8 rules
-keep class * extends android.content.BroadcastReceiver { <init>(); }
-keep class * extends android.app.Service { <init>(); }
-keepclassmembers enum com.aksharganji23.plugo.** { *; }
