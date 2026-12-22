import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun setting(name: String): String = ((project.findProperty(name) as String?) ?: System.getenv(name) ?: "").trim()

// مفتاح المتجر السري: لا يوجد في المستودع أبدًا. يُقرأ من متغيرات البيئة (أو gradle.properties في جهازك):
//   HAMISH_KEYSTORE (مسار الملف) أو HAMISH_KEYSTORE_B64 (الملف نفسه بترميز base64)،
//   HAMISH_KEYSTORE_PASSWORD و HAMISH_KEY_ALIAS و HAMISH_KEY_PASSWORD.
// بدونه تُبنى نسخة تجربة بمفتاح التجربة (keystore/mynotes.jks) وفيها وضع Premium التجريبي.
val storeKeyFile: File? = when {
    setting("HAMISH_KEYSTORE").isNotEmpty() -> file(setting("HAMISH_KEYSTORE"))
    setting("HAMISH_KEYSTORE_B64").isNotEmpty() -> layout.buildDirectory.file("secret/upload.jks").get().asFile.also {
        it.parentFile.mkdirs()
        it.writeBytes(Base64.getMimeDecoder().decode(setting("HAMISH_KEYSTORE_B64")))
    }
    else -> null
}
val storeBuild = storeKeyFile != null

/** بصمة SHA-256 لشهادة المفتاح، ليتحقق التطبيق وقت التشغيل أنه لم يُعَد توقيعه. */
fun certSha256(file: File, password: String, alias: String): String {
    val ks = KeyStore.getInstance(file, password.toCharArray())
    return MessageDigest.getInstance("SHA-256").digest(ks.getCertificate(alias).encoded).joinToString("") { "%02x".format(it) }
}

android {
    namespace = "com.hamishnotes.app"
    testOptions { unitTests { isIncludeAndroidResources = true } }
    compileSdk = 36
    defaultConfig {
        // HAMISH PRO: تطبيق مستقل بالذكاء الاصطناعي، يُثبَّت بجانب تطبيق المتجر ويحدّث PRO السابق.
        // لا يتغير الاسم ولا مفتاح التوقيع (keystore/mynotes.jks) كي تبقى بيانات المستخدم.
        applicationId = "com.mynotes.app.pro"
        if (storeBuild) throw GradleException("نسخة PRO تُوقَّع بمفتاح التجربة فقط")
        buildConfigField("boolean", "PRO", "true")
        // -PTEST_APP=true: نسخة قياس منفصلة اسمها TEST، تُثبَّت بجانب التطبيق لا فوقه، وفيها مؤقت القراءة
        val testApp = setting("TEST_APP").equals("true", ignoreCase = true)
        if (testApp && storeBuild) throw GradleException("نسخة TEST لا تُبنى بمفتاح المتجر")
        buildConfigField("boolean", "TEST_APP", testApp.toString())
        manifestPlaceholders["appLabel"] = if (testApp) "TEST" else "HAMISH PRO"
        if (testApp) {
            applicationIdSuffix = ".test"
            ndk { abiFilters += setting("TEST_ABI").ifEmpty { "arm64-v8a" } }
        }
        minSdk = 26
        // شرط Google Play للتطبيقات الجديدة والتحديثات منذ أغسطس 2026
        targetSdk = 36
        // رقم يزيد مع كل بناء على GitHub Actions، فيُثبَّت كل APK جديد كتحديث فوق القديم
        // نسخة المتجر: VERSION_CODE (يجب أن يزيد مع كل رفع إلى Google Play) و VERSION_NAME الظاهر للمستخدم.
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = setting("VERSION_CODE").toIntOrNull() ?: (100 + run)
        versionName = setting("VERSION_NAME").ifEmpty { "1.0.$run" }
        // معرّف عميل Google (من نوع Web) لتسجيل الدخول، من مشروع Google Cloud الخاص بحساب المطوّر studio.hamish@gmail.com.
        // من gradle.properties أو متغير البيئة GOOGLE_WEB_CLIENT_ID. السر (client secret) لا يوضع في التطبيق أبدًا:
        // مكانه Supabase ← Authentication ← Providers ← Google فقط.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${setting("GOOGLE_WEB_CLIENT_ID")}\"")
        // Supabase: الرابط والمفتاح العام (anon) فقط، وكلاهما ليس سرًا؛ لا مفاتيح سرية في التطبيق.
        // قيم افتراضية هنا كي يعمل البناء المحلي و GitHub Actions دون متغيرات إضافية.
        val supabaseUrl = setting("SUPABASE_URL").ifEmpty { "https://nuwbcgpsyrdqaqzablis.supabase.co" }
        val supabaseAnon = setting("SUPABASE_ANON_KEY").ifEmpty {
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im51d2JjZ3BzeXJkcWFxemFibGlzIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTMzNjQ2ODgsImV4cCI6MjEwODk0MDY4OH0.7umRZmCBShbped48zBM_r_5RX6qBsWg165VHcnKWeO4"
        }
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnon\"")
        // رقم مشروع Google Cloud لـ Play Integrity (ليس سرًا): المشروع الحالي 769777388576، ومالكه studio.hamish@gmail.com،
        // ويُربط في Play Console ← App integrity. يمكن تغييره بالمتغير CLOUD_PROJECT_NUMBER.
        buildConfigField("long", "CLOUD_PROJECT_NUMBER", setting("CLOUD_PROJECT_NUMBER").ifEmpty { "769777388576" } + "L")
        // RevenueCat: المفتاح العام لتطبيق Google Play (يبدأ بـ goog_)؛ عام وليس سرًا. المفتاح السري (sk_) في Supabase فقط.
        // نسخ التجربة: مفتاح Test Store من RevenueCat (يبدأ بـ test_) افتراضيًا، فتعمل شاشة الاشتراك والشراء التجريبي
        // دون Google Play. نسخة المتجر لا تأخذ هذه القيمة أبدًا: تشترط مفتاح goog_ صريحًا (انظر أدناه).
        val rcKey = setting("REVENUECAT_API_KEY").ifEmpty { if (storeBuild) "" else "test_scwkJaAlyHrpdXlyshmEcZjqRam" }
        buildConfigField("String", "REVENUECAT_API_KEY", "\"$rcKey\"")
        buildConfigField("String", "PREMIUM_PRODUCT", "\"${setting("PREMIUM_PRODUCT").ifEmpty { "hamish_premium" }}\"")
        // الإطلاق المجاني: يبدأ التطبيق وكل المزايا مفتوحة، بلا أقفال ولا شاشة اشتراك ولا RevenueCat.
        // يتبع مفتاح التشغيل عن بُعد (Supabase ← app_config ← subscriptions.enabled): تشغيله يفعّل الاشتراك دون تحديث.
        // مفعّل افتراضيًا في نسخة المتجر؛ FREE_LAUNCH=false يبني نسخة بالاشتراك مباشرة.
        // نسخ التجربة تبقى بالاشتراك التجريبي (Test Store) إلا إن مُرِّر FREE_LAUNCH=true.
        val freeLaunch = setting("FREE_LAUNCH").ifEmpty { storeBuild.toString() }.toBoolean()
        buildConfigField("boolean", "FREE_LAUNCH", freeLaunch.toString())
        // وضع Premium التجريبي موجود فقط في نسخ التجربة؛ يُحذف من نسخة المتجر عند البناء
        buildConfigField("boolean", "TEST_PREMIUM", (!storeBuild).toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // مفتاح التجربة (keystore/mynotes.jks): للنسخ التي تُثبَّت يدويًا فقط، لا يُرفع به إلى المتجر
    signingConfigs {
        create("stable") {
            storeFile = rootProject.file("keystore/mynotes.jks")
            storePassword = "mynotes-update-key"
            keyAlias = "mynotes"
            keyPassword = "mynotes-update-key"
        }
        if (storeKeyFile != null) create("store") {
            storeFile = storeKeyFile
            storePassword = setting("HAMISH_KEYSTORE_PASSWORD")
            keyAlias = setting("HAMISH_KEY_ALIAS").ifEmpty { "upload" }
            keyPassword = setting("HAMISH_KEY_PASSWORD").ifEmpty { setting("HAMISH_KEYSTORE_PASSWORD") }
        }
    }
    val signer = signingConfigs.getByName(if (storeBuild) "store" else "stable")
    // الشهادات المسموح بها: مفتاح هذا البناء، ومفتاح Google Play (من Play Console ← App signing).
    // نسخة المتجر يوقّعها Google بمفتاحه، فبدون بصمته يتوقف الفحص (وإلا رُفضت النسخة الأصلية نفسها).
    val playSigners = setting("PLAY_SIGNING_SHA256").split(',').map { it.replace(":", "").trim().lowercase() }.filter { it.isNotEmpty() }
    // نسخة المتجر يوقّعها Google بمفتاحه، فبدون بصمته (من Play Console ← App signing) يتعطّل فحص التوقيع
    // وقت التشغيل كليًا. لا نسمح بذلك صامتًا في نسخة متجر: نفشل البناء إلا بتصريح صريح للتجربة.
    val allowUnverified = setting("ALLOW_UNVERIFIED_SIGNER").equals("true", ignoreCase = true)
    if (storeBuild && playSigners.isEmpty() && !allowUnverified) {
        throw GradleException(
            "PLAY_SIGNING_SHA256 غير مضبوط لنسخة المتجر: فحص التوقيع وقت التشغيل سيتعطّل. " +
                "ضع بصمة مفتاح Google من Play Console ← App signing، أو مرّر ALLOW_UNVERIFIED_SIGNER=true للتجربة فقط."
        )
    }
    // نسخة المتجر لا تُبنى دون معرّف عميل Google (تسجيل الدخول).
    if (storeBuild) {
        if (setting("GOOGLE_WEB_CLIENT_ID").isEmpty()) throw GradleException("نسخة المتجر تحتاج GOOGLE_WEB_CLIENT_ID (معرّف عميل Web من Google Cloud). انظر CHECKLIST.md.")
        if (setting("CLOUD_PROJECT_NUMBER").isNotEmpty() && setting("CLOUD_PROJECT_NUMBER").toLongOrNull() == null) throw GradleException("CLOUD_PROJECT_NUMBER يجب أن يكون رقم المشروع (Project number) لا اسمه")
        // مفتاح RevenueCat: Google لا يسمح بإنشاء منتج الاشتراك قبل رفع أول نسخة، فأول نسخة تُبنى دونه
        // (الاشتراك فيها غير متاح، والباقي يعمل). إن وُجد فيجب أن يكون مفتاح Google Play (goog_)، لا مفتاح Test Store.
        val rc = setting("REVENUECAT_API_KEY")
        if (rc.isEmpty() && setting("FREE_LAUNCH").equals("false", ignoreCase = true)) throw GradleException("FREE_LAUNCH=false (الاشتراك مفعّل) يحتاج REVENUECAT_API_KEY (goog_)")
        if (rc.isEmpty()) logger.warn("REVENUECAT_API_KEY غير مضبوط: الاشتراك غير متاح في هذه النسخة (مناسب لأول رفع فقط)")
        else if (!rc.startsWith("goog_")) throw GradleException("REVENUECAT_API_KEY في نسخة المتجر يجب أن يكون المفتاح العام لتطبيق Google Play في RevenueCat (يبدأ بـ goog_)، لا مفتاح test_ ولا المفتاح السري")
    }
    if (storeBuild && playSigners.isEmpty()) logger.warn("ALLOW_UNVERIFIED_SIGNER: فحص التوقيع وقت التشغيل معطّل في هذا البناء (للتجربة فقط)")
    val signers = if (storeBuild && playSigners.isEmpty()) ""
    else (listOf(certSha256(signer.storeFile!!, signer.storePassword!!, signer.keyAlias!!)) + playSigners).joinToString(",")
    defaultConfig.buildConfigField("String", "SIGNERS", "\"$signers\"")
    buildTypes {
        getByName("debug") {
            signingConfig = signer
        }
        // نسخة الاستخدام: محسّنة ومضغوطة (R8) وغير قابلة للتصحيح، فتعمل Compose بأقصى سرعة.
        // نسخ التجربة بنفس مفتاح التجربة، فتُثبَّت كتحديث فوق النسخة الحالية.
        getByName("release") {
            signingConfig = signer
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint { checkReleaseBuilds = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // النماذج تُقرأ من ملف التطبيق مباشرة دون نسخها إلى الذاكرة، فلا تُضغط
    androidResources { noCompress += listOf("onnx", "litertlm") }
    // المكتبتان تحملان نسخة من مكتبة C++ نفسها. مكتبتا القراءة المحسّنة لأجهزة arm64 فقط حتى لا يكبر الملف؛
    // باقي التطبيق لكل المعالجات، وعلى غير arm64 تبقى القراءة العادية (RichReader.unavailable).
    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
            for (abi in listOf("armeabi-v7a", "x86", "x86_64")) {
                excludes += "lib/$abi/libopencv_java4.so"
                excludes += "lib/$abi/libonnxruntime.so"
                excludes += "lib/$abi/libonnxruntime4j_jni.so"
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // حالات الاختبار المرجعية (ملف PDF المرفق) مشتركة بين اختبارات JVM واختبارات الجهاز
    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("test").resources.srcDir("src/sharedTest/assets")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
        getByName("androidTest").assets.srcDir("src/sharedTest/assets")
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // أيقونات Material: لم تعد تأتي مع material3 منذ Compose 1.8 (آخر إصدار 1.7.8، خارج BOM)
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:1.9.3")
    // يثبّت ملفات الأداء الجاهزة (Baseline Profiles) لمكتبات Compose: فتح أسرع وتمرير أنعم من أول تشغيل
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // ترجمة مصطلح بالضغط المطول (حزمة لغة تُنزَّل مرة واحدة ثم تعمل دون إنترنت)
    implementation("com.google.mlkit:translate:17.0.3")
    // تحويل الخط اليدوي إلى نص (حزمة لغة تُنزَّل مرة واحدة)
    // 19.0.0: مكتبتها الأصلية تدعم صفحات الذاكرة 16 KB (شرط Google Play)
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    implementation("androidx.core:core-ktx:1.13.1")
    // ويدجيز الشاشة الرئيسية
    implementation("androidx.glance:glance-appwidget:1.2.0")
    // تسجيل الدخول بحساب Google (Credential Manager)
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // الاشتراك عبر Google Play، والتحقق من أن النسخة أصلية من المتجر
    implementation("com.android.billingclient:billing:9.1.0")
    // RevenueCat: الشراء والاستعادة وحالة الاشتراك (entitlement «premium»)، وشاشة الاشتراك (Paywall)
    // ومركز العملاء (Customer Center) الجاهزتان من purchases-ui. 11.x مبنية بـ Kotlin 2.2 و Billing 9.1.
    implementation("com.revenuecat.purchases:purchases:11.7.0")
    implementation("com.revenuecat.purchases:purchases-ui:11.7.0")
    implementation("com.google.android.play:integrity:1.6.0")
    // فتح المستندات المقفلة بالبصمة
    implementation("androidx.biometric:biometric:1.1.0")
    // قراءة النص الرقمي داخل PDF (يدعم العربية) والكتابة على PDF عند الحفظ
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // القراءة المحسّنة للملخصات: مشغّل النماذج (MIT) ومعالجة الصور (Apache 2.0). النماذج في assets/rich.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("org.opencv:opencv:4.12.0")
    // الذكاء الاصطناعي على الجهاز دون إنترنت (LiteRT-LM من Google، Apache 2.0)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")

    testImplementation("junit:junit:4.13.2")
    // نفس المكتبتين لنظام الحاسوب: اختبار جودة القراءة دون جهاز
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("org.openpnp:opencv:4.9.0-0")
    // اختبارات الواجهة على الحاسوب (سحب العناصر من النافذة إلى الصفحة) بلا جهاز
    testImplementation("org.robolectric:robolectric:4.14.1") {
        // مكتبة الرسم الأصلية (≈160MB) غير لازمة: الاختبارات تقيس المواضع لا البكسلات
        exclude(group = "org.robolectric", module = "nativeruntime-dist-compat")
    }
    testImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // نشاط فارغ لاختبارات الواجهة: في نسخة debug فقط (النسخة التي تُثبَّت هي release)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
