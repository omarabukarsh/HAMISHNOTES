# MyNotes — قواعد R8 لنسخة الاستخدام

# pdfbox-android: يحمّل الخطوط والموارد ويستخدم الانعكاس داخليًا؛ نبقيه كما هو
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**

# ML Kit يأتي بقواعده؛ تحذيرات فقط
-dontwarn com.google.mlkit.**

# أسماء التعدادات تُحفظ في الإعدادات وتُقرأ بـ valueOf
-keepclassmembers enum com.hamishnotes.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# أرقام الأسطر في تقارير الأعطال، دون أسماء الملفات الأصلية (لا تكشف أين يقع كود الاشتراك)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# صعوبة أكبر في قراءة الكود المفكوك: كل الأصناف في حزمة واحدة بأسماء قصيرة
-repackageclasses ''
-allowaccessmodification

# لا رسائل تتبّع في نسخة الاستخدام
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Credential Manager (تسجيل الدخول بـ Google): حسب توصية توثيق androidx.credentials
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

# ويدجيز الشاشة الرئيسية: أزرار المراجعة تُنشأ باسم صنفها
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
# ويدجيز الشاشة الرئيسية: Glance يتعرّف على كل ويدجت باسم صنفها، فلا تُدمج الأصناف ولا تُغيَّر أسماؤها
# (دُمجت في نسخة سابقة تحت اسم واحد فصارت ويدجت تُرسم مكان أخرى)
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }

# القراءة المحسّنة: المكتبتان تناديان هذه الأصناف من الكود الأصلي (JNI) بأسمائها
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# النموذج اللغوي: مكتبته تنادي أصنافها من الكود الأصلي (JNI) بأسمائها
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
