package com.hamishnotes.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** مكتبة مفتوحة المصدر أو مكوّن مستخدم في التطبيق، وترخيصه. */
private class OssItem(val name: String, val owner: String, val license: String, val asset: String?)

private val ossItems = listOf(
    OssItem("Jetpack Compose, AndroidX (Activity, Core, Fragment, Biometric, Profile Installer)", "The Android Open Source Project / Google", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("Kotlin, kotlinx.coroutines", "JetBrains s.r.o.", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("PdfBox-Android (based on Apache PDFBox)", "Tom Roush; The Apache Software Foundation", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("Almarai font", "Boutros Fonts", "SIL Open Font License 1.1", "ofl-1.1.txt"),
    OssItem("Liberation Serif, Liberation Sans fonts", "Red Hat, Inc.", "SIL Open Font License 1.1", "ofl-1.1.txt"),
    OssItem("Carlito font", "tyPoland Lukasz Dziedzic", "SIL Open Font License 1.1", "ofl-1.1.txt"),
    OssItem("Caladea font", "Carolina Giovagnoli, Andrés Torresi (Huerta Tipográfica)", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("Caveat font", "The Caveat Project Authors", "SIL Open Font License 1.1", "ofl-caveat.txt"),
    OssItem("Amiri font", "The Amiri Project Authors", "SIL Open Font License 1.1", "ofl-amiri.txt"),
    OssItem("Architects Daughter font", "Kimberly Geswein", "SIL Open Font License 1.1", "ofl-architectsdaughter.txt"),
    OssItem("Aref Ruqaa font", "The Aref Ruqaa Project Authors", "SIL Open Font License 1.1", "ofl-arefruqaa.txt"),
    OssItem("Covered By Your Grace font", "Kimberly Geswein", "SIL Open Font License 1.1", "ofl-coveredbyyourgrace.txt"),
    OssItem("Dancing Script font", "The Dancing Script Project Authors", "SIL Open Font License 1.1", "ofl-dancingscript.txt"),
    OssItem("Gloria Hallelujah font", "Kimberly Geswein", "SIL Open Font License 1.1", "ofl-gloriahallelujah.txt"),
    OssItem("Indie Flower font", "The Indie Flower Authors", "SIL Open Font License 1.1", "ofl-indieflower.txt"),
    OssItem("Patrick Hand font", "Patrick Wagesreiter", "SIL Open Font License 1.1", "ofl-patrickhand.txt"),
    OssItem("Rakkas font", "The Rakkas Project Authors", "SIL Open Font License 1.1", "ofl-rakkas.txt"),
    OssItem("Reem Kufi font", "The Reem Kufi Project Authors", "SIL Open Font License 1.1", "ofl-reemkufi.txt"),
    OssItem("Shadows Into Light font", "Kimberly Geswein", "SIL Open Font License 1.1", "ofl-shadowsintolight.txt"),
    OssItem("Tajawal font", "Boutros International", "SIL Open Font License 1.1", "ofl-tajawal.txt"),
    OssItem("Vibes font", "The Vibes Project Authors", "SIL Open Font License 1.1", "ofl-vibes.txt"),
    OssItem("Google Fonts library (downloaded on request)", "Each font's authors", "SIL Open Font License 1.1 or Apache License 2.0 (each font's own license)", "ofl-1.1.txt"),
    OssItem("Phosphor Icons", "Phosphor Icons", "MIT License", "mit-phosphor.txt"),
    OssItem(
        "Google ML Kit (text recognition, translation, digital ink recognition)", "Google LLC",
        "Google APIs Terms of Service and ML Kit Terms (not open source; free to use)", null
    ),
    OssItem("PaddleOCR and PaddleX models (PP-OCRv5 text detection, PP-OCRv5 Arabic, SLANet_plus, PP-DocLayout-S)", "PaddlePaddle Authors", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("OpenCV", "OpenCV team and contributors", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("ONNX Runtime", "Microsoft Corporation", "MIT License", "mit-onnxruntime.txt"),
    OssItem("LiteRT-LM", "Google LLC", "Apache License 2.0", "apache-2.0.txt"),
    OssItem("Gemma 3 270M, modified (study model), and its training data", "Google LLC; modified by Hamish Studio", "Gemma Terms of Use (not open source; free to use); data: Apache 2.0, MIT, CC BY 4.0", "gemma-terms.txt"),
    OssItem("Pix2Text MFR 1.5 (formula model)", "Breezedeus", "MIT License", "mit-pix2text.txt")
)

/** «تراخيص المكتبات المفتوحة»: قائمة بالمكوّنات وتراخيصها مع النص الكامل للترخيص. */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf<Pair<String, String>?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("تراخيص المكتبات المفتوحة", "Open-source licenses")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text(
                    L("يستخدم «Special notebook» المكوّنات التالية وفق تراخيصها. انقر على أي منها لقراءة نص الترخيص.",
                        "Special notebook uses the following components under their licenses. Tap one to read its license text."),
                    fontSize = 13.sp, color = Palette.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                ossItems.forEach { it ->
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = it.asset != null) {
                            val txt = try {
                                ctx.assets.open("licenses/" + it.asset).bufferedReader().readText()
                            } catch (t: Throwable) {
                                it.license
                            }
                            shown = it.name to txt
                        }.padding(vertical = 8.dp)
                    ) {
                        Text(it.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                        Text(it.owner, fontSize = 12.sp, color = Palette.TextSecondary)
                        Text(it.license, fontSize = 12.sp, color = Palette.NavyText)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close")) } }
    )
    shown?.let { (name, txt) ->
        AlertDialog(
            onDismissRequest = { shown = null },
            title = { Text(name, fontSize = 16.sp) },
            text = {
                Text(
                    txt, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())
                )
            },
            confirmButton = { TextButton(onClick = { shown = null }) { Text(L("رجوع", "Back")) } }
        )
    }
}

/** شروط Gemma تُلزم من يوزّع نموذجًا مبنيًا عليه أن ينقل قيود استخدامه (PRO وحدها فيها النموذج). */
private fun gemmaNote(): String = if (!BuildConfig.PRO) "" else L(
    " يعمل الذكاء بنموذج Gemma معدَّل داخل التطبيق. Gemma is provided under and subject to the Gemma Terms of Use found at gemma.ai/resources/terms. لا يجوز استخدامه في أي استخدام تمنعه سياسة الاستخدام المحظور لـ Gemma (gemma.ai/resources/prohibited-use) ولا بما يخالف القوانين؛ وهذه القيود جزء ملزم من هذه الشروط.",
    " The AI runs a modified Gemma model inside the app. Gemma is provided under and subject to the Gemma Terms of Use found at gemma.ai/resources/terms. You must not use it for any use restricted by the Gemma Prohibited Use Policy (gemma.ai/resources/prohibited-use) or in violation of applicable laws; these restrictions are a binding part of these terms."
)

/** ما يخص نسخة PRO وحدها، قبل نص السياسة العام. */
private fun proPrivacy(): String = L(
    """HAMISH PRO
• لا حساب ولا اشتراك في هذه النسخة، فلا تُرسل بيانات حساب أو شراء.
• الذكاء الاصطناعي نموذج موجود داخل التطبيق ويعمل على جهازك، ولا تُرسل ملفاتك ولا ملخصاتك إلى أي نموذج على الإنترنت.
• إن فعّلت «الشرح والتصحيح من الإنترنت» أو «لترتيب العناوين» (مطفأ افتراضيًا): تُرسل كلمات البحث فقط (اسم الموضوع وعنوان القسم وبعض كلماته، أو كلمات النص الذي تشرحه أو نقاط الملخص التي تقارنها) إلى MedlinePlus وopenFDA وEurope PMC وويكيبيديا، وإلى DuckDuckGo أو Brave إن وضعت مفتاحه، وقد تُفتح صفحات من نتائجهما. يصل هذه المواقع عنوان IP كأي طلب.

""",
    """HAMISH PRO
• This version has no account and no subscription, so no account or purchase data is sent.
• The AI is a model built into the app and runs on your device; your files and summaries are never sent to an online model.
• If you turn on “Explain and check from the internet” or “to order headings” (off by default): only search words (topic name, section title and some of its words, or words of the text you explain or the summary points you check) are sent to MedlinePlus, openFDA, Europe PMC and Wikipedia, and to DuckDuckGo, or Brave if you add its key; pages from their results may be opened. These sites receive your IP address, as with any request.

"""
)

/** نص سياسة الخصوصية (يُولَّد من نفس مصدر PRIVACY_POLICY.md و site/privacy). */
fun privacyText(): String = (if (BuildConfig.PRO) proPrivacy() else "") + L(
    """سياسة الخصوصية — Special notebook

آخر تحديث: 9 ديسمبر 2026
التطبيق: Special notebook (com.hamishnotes.app) · المطوّر: Hamish Studio · للتواصل: studio.hamish@gmail.com

الخلاصة
• ملفاتك وملاحظاتك على جهازك فقط، ولا نرفعها ولا نطّلع عليها.
• نحفظ على خادمنا الحد الأدنى اللازم لحسابك واشتراكك فقط.
• لا إعلانات، ولا بيع للبيانات، ولا أدوات تتبّع أو تحليلات.
• يمكنك حذف حسابك وبياناته في أي وقت، من التطبيق أو من موقعنا.

1. ما يبقى على جهازك فقط
• ملفات PDF، والكتابة، والتمييز، والملخصات، والبطاقات، والخرائط الذهنية، والتسجيلات الصوتية، والصور والملصقات التي تضيفها، وإحصاءات الدراسة، والإعدادات: كلها داخل التطبيق على جهازك ولا تُرسل إلينا.
• الصور: تختار الصور بأداة اختيار الصور في Android، فلا يرى التطبيق إلا ما تختاره، ولا نطلب الوصول إلى مكتبة صورك. تبقى نسخة من كل صورة تختارها في «صور استخدمتها» على جهازك حتى تزيلها.
• النسخ الاحتياطي: إن فعّلت النسخ الاحتياطي في جهازك أو نقلت بياناتك إلى هاتف جديد، فقد يضم Android بيانات التطبيق إلى نسختك الاحتياطية في حسابك في Google. هذه النسخة لك وتديرها Google، ولا نصل إليها.

2. البيانات التي نجمعها ولماذا
• حساب Google (اختياري، ولازم فقط للاشتراك أو استعادته): البريد الإلكتروني والاسم ومعرّف حسابك في Google ورابط صورة الملف الشخصي، لإنشاء حسابك وربط اشتراكك به. وتسجّل خدمة الحسابات أيضًا أوقات تسجيل الدخول وعناوين IP في سجل أمني.
• الاشتراك: رمز الشراء، والمنتج، والخطة، وحالتها، وتاريخ انتهائها، وفترة التجربة، للتحقق من اشتراكك وتفعيل Premium. لا نحصل على بيانات بطاقتك أبدًا، فالدفع تديره Google.
• معرّف الجهاز: رمز مستعار ناتج عن تشفير معرّف التطبيق في جهازك. لا يتضمن اسمك، ونعامله كبيانات شخصية. يُستخدم لربط Premium بجهازك ومنع نسخه.
• فحص سلامة التطبيق (Google Play Integrity): يؤكد أن التطبيق نسخة أصلية من Google Play وأن الجهاز سليم. لا نحفظ نتيجته مع معرّف الجهاز إلا إذا فشل، لمنع النسخ المعدّلة والاحتيال.
• سجلات تقنية: يحفظ مزوّد الخادم سجلات قصيرة المدة (مثل وقت الطلب وعنوان IP) للأمان وتشخيص الأعطال، ولا نستخدمها لتحديد موقعك أو تكوين ملف عنك.

3. الأسس القانونية
تنفيذ ما تطلبه (حسابك واشتراكك)، ومصلحتنا المشروعة في الأمان ومنع الاحتيال (فحص السلامة والسجلات)، والتزاماتنا القانونية.

4. الخدمات والجهات الأخرى
• Supabase: الخادم وقاعدة البيانات، في فرانكفورت، ألمانيا (الاتحاد الأوروبي).
• Google: تسجيل الدخول بحساب Google، والدفع عبر Google Play، وPlay Integrity، وفق سياسة خصوصية Google: https://policies.google.com/privacy
• RevenueCat (الولايات المتحدة): يدير الاشتراك نيابة عنا. يصله معرّف حسابك (نفس المعرّف العشوائي في خادمنا، لا بريدك)، وسجلات شرائك من Google Play، ومعلومات تقنية عن الجهاز والتطبيق (مثل طراز الجهاز وإصدار النظام والتطبيق والبلد ومعرّف التثبيت)، للتحقق من الاشتراك ومتابعته. سياسة خصوصيته: https://www.revenuecat.com/privacy
• Google ML Kit: قراءة النص والترجمة وتحويل الكتابة إلى نص تعمل على جهازك، ولا يُرسل محتوى ملفاتك. تُنزَّل حزم اللغات من Google مرة واحدة، وترسل المكتبة إلى Google بيانات تشخيصية تقنية لا تتضمن اسمك ولا محتواك (https://developers.google.com/ml-kit/android-data-disclosure).
• مكتبة الخطوط: عند تنزيل خط يجلبه التطبيق من مكتبة Google Fonts العامة عبر GitHub (raw.githubusercontent.com) أو jsDelivr (cdn.jsdelivr.net). يصلهما عنوان IP ووقت الطلب كأي تنزيل، ولا نرسل شيئًا آخر.
• تطبيقات تختارها: عند مشاركة ملف أو تصديره أو تحويل ملف باوربوينت، يذهب الملف إلى التطبيق الذي تختاره، وفق سياسته.
يعالج هؤلاء المزوّدون البيانات فقط لتقديم خدمتهم. لا نبيع بياناتك ولا نشاركها مع المعلنين أو غيرهم، إلا إذا ألزمنا القانون بذلك.

5. الأذونات
• الميكروفون: فقط عند تسجيل المحاضرة، والتسجيل يبقى على جهازك.
• الإشعارات: فقط لتذكير المذاكرة اليومي الاختياري.
• الصور: لا إذن للصور؛ تُختار الصور بأداة اختيار الصور في Android.
• البصمة أو قفل الجهاز: يتحقق منها نظام Android عند فتح مستند مقفل، ولا نحصل على بصمتك. الرمز السري محفوظ مشفّرًا على جهازك.
• الإنترنت: فقط للحساب والاشتراك وحزم اللغات والخطوط.

6. مدة الحفظ والحذف
• بيانات الحساب والاشتراك (في خادمنا ولدى RevenueCat): حتى تحذف حسابك.
• نتائج فحص السلامة الفاشلة: 90 يومًا، ثم تُحذف تلقائيًا.
• السجلات التقنية: مدة قصيرة يحددها مزوّد الخادم.
• فواتير الشراء: تحتفظ بها Google وفق سياستها.
• احذف حسابك من التطبيق (الإعدادات ← الحساب ← حذف حسابي) فيُحذف فورًا، أو اطلب الحذف بالبريد من عنوان حسابك فننفّذه خلال 7 أيام. صفحة الحذف: https://omarabukarsh.github.io/hamishnotes-site/delete/
• حذف الحساب يحذف حسابك وبيانات اشتراكك وسجلات الفحص من خادمنا، ويحذف سجلك لدى RevenueCat، ويلغي تجديد اشتراكك في Google Play.
• حذف التطبيق يحذف ملفاته من جهازك، إلا ما في نسختك الاحتياطية إن كانت مفعّلة.

7. أين تُعالج البيانات
تُخزَّن بياناتك في الاتحاد الأوروبي (ألمانيا)، ويعالج RevenueCat بيانات الاشتراك أيضًا في الولايات المتحدة. يدير المطوّر البيانات من خارج الاتحاد الأوروبي، وتعالج Google و RevenueCat البيانات وفق ضماناتهما (مثل البنود التعاقدية القياسية).

8. الأمان
اتصال مشفّر (HTTPS)، ووصول مقيّد لقاعدة البيانات فلا يصل كل مستخدم إلا إلى بياناته، وتفعيل Premium موقّع رقميًا.

9. حقوقك
يمكنك الاطلاع على بياناتك أو تصحيحها أو حذفها أو تصديرها، والاعتراض على معالجتها أو تقييدها. راسلنا على studio.hamish@gmail.com ونرد خلال 30 يومًا. إن كنت في الاتحاد الأوروبي أو المملكة المتحدة أو ما يماثلهما فيمكنك أيضًا تقديم شكوى إلى هيئة حماية البيانات لديك.

10. الأطفال
Special notebook أداة دراسة عامة، غير موجّهة للأطفال دون 13 عامًا. لا نجمع عن علم بيانات أطفال دون 13 عامًا؛ إن علمت أن طفلًا أنشأ حسابًا فراسلنا لنحذفه.

11. التغييرات
نغيّر تاريخ «آخر تحديث» كلما تغيّرت هذه السياسة، ونخبرك داخل التطبيق بالتغييرات المهمة.

12. التواصل
Hamish Studio · studio.hamish@gmail.com""",
    """Privacy Policy — Special notebook

Last updated: December 9, 2026
App: Special notebook (com.hamishnotes.app) · Developer: Hamish Studio · Contact: studio.hamish@gmail.com

Summary
• Your files and notes stay on your device. We never upload or see them.
• Our server keeps only the minimum needed for your account and subscription.
• No ads, no selling of data, no tracking or analytics tools.
• You can delete your account and its data at any time, in the app or on our website.

1. What stays on your device only
• PDFs, handwriting, highlights, summaries, cards, mind maps, audio recordings, photos and stickers you add, study stats and settings are stored inside the app on your device and are never sent to us.
• Photos: you pick photos with the Android photo picker, so the app sees only the photos you choose; we never ask for access to your photo library. A copy of each photo you pick stays in "Recently used" on your device until you remove it.
• Backup: if you turn on device backup or move your data to a new phone, Android may include the app's data in your own backup in your Google account. That backup is yours and managed by Google; we cannot access it.

2. Data we collect and why
• Google account (optional, needed only to subscribe or restore a subscription): email address, name, Google account identifier and profile picture link, to create your account and link your subscription to it. The account service also records sign-in times and IP addresses in a security log.
• Subscription: purchase token, product, plan, status, expiry date and free-trial state, to verify your subscription and unlock Premium. We never receive your card details; Google handles payment.
• Device identifier: a pseudonymous code made by hashing the app's identifier on your device. It does not contain your name, and we treat it as personal data. Used to bind Premium to your device and prevent copying.
• App integrity check (Google Play Integrity): confirms the app is the genuine copy from Google Play and the device is not compromised. Only if the check fails do we store its result with the device identifier, to prevent modified copies and fraud.
• Technical logs: our hosting provider keeps short-lived logs (such as request time and IP address) for security and troubleshooting. We do not use them to locate or profile you.

3. Legal bases
Performing what you ask for (your account and subscription), our legitimate interest in security and fraud prevention (integrity checks and logs), and our legal obligations.

4. Services and other recipients
• Supabase: server and database, in Frankfurt, Germany (EU).
• Google: Google sign-in, Google Play billing and Play Integrity, under the Google Privacy Policy: https://policies.google.com/privacy
• RevenueCat (United States): manages the subscription for us. It receives your account identifier (the same random ID as on our server, not your email), your Google Play purchase records, and technical device and app information (such as device model, OS and app version, country and an install identifier), to verify and track the subscription. Privacy policy: https://www.revenuecat.com/privacy
• Google ML Kit: page text reading, translation and handwriting-to-text run on your device; the content of your files is not sent. Language packs are downloaded from Google once, and the library sends Google technical diagnostics that do not include your name or content (https://developers.google.com/ml-kit/android-data-disclosure).
• Font library: when you download a font, the app fetches it from the public Google Fonts library through GitHub (raw.githubusercontent.com) or jsDelivr (cdn.jsdelivr.net). They receive your IP address and the request time like any download; we send nothing else.
• Apps you choose: when you share, export or convert a PowerPoint file, the file goes to the app you pick, under that app's policy.
These providers process data only to provide their service. We do not sell your data or share it with advertisers or anyone else, except where the law requires it.

5. Permissions
• Microphone: only when you use lecture recording; recordings stay on your device.
• Notifications: only for the optional daily study reminder.
• Photos: no photo permission; photos are chosen with the Android photo picker.
• Fingerprint or device lock: Android verifies you when you open a locked document; the app never receives your fingerprint. The PIN is stored hashed on your device.
• Internet: only for your account, subscription, language packs and fonts.

6. Retention and deletion
• Account and subscription data (on our server and at RevenueCat): until you delete your account.
• Failed integrity-check results: 90 days, then deleted automatically.
• Technical logs: a short period set by the hosting provider.
• Purchase receipts: kept by Google under its own policy.
• Delete your account in the app (Settings → Account → Delete my account), which takes effect immediately, or by email request from the account's address, which we complete within 7 days. Web page: https://omarabukarsh.github.io/hamishnotes-site/delete/
• Deleting your account deletes your account, subscription data and integrity records from our server, deletes your record at RevenueCat, and cancels your Google Play renewal.
• Uninstalling the app deletes its files from your device, except anything in your own backup if it is turned on.

7. Where data is processed
Your data is stored in the European Union (Germany). Subscription data is also processed by RevenueCat in the United States. The developer manages the data from outside the EU, and Google and RevenueCat process data under their own safeguards (such as standard contractual clauses).

8. Security
Encrypted connections (HTTPS), database access restricted so each user can reach only their own data, and digitally signed Premium activation.

9. Your rights
You can access, correct, delete or export your data, and object to or restrict its processing. Email studio.hamish@gmail.com and we will reply within 30 days. If you are in the EU/EEA, the UK or a similar jurisdiction, you can also complain to your data protection authority.

10. Children
Special notebook is a general study tool and is not directed at children under 13. We do not knowingly collect data from children under 13; if you believe a child has created an account, contact us and we will delete it.

11. Changes
We update the "Last updated" date whenever this policy changes, and tell you in the app about important changes.

12. Contact
Hamish Studio · studio.hamish@gmail.com"""
)

@Composable
fun PrivacyDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("سياسة الخصوصية", "Privacy policy")) },
        text = {
            Text(privacyText(), fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close")) } }
    )
}


/** نص شروط الاستخدام (يُولَّد من نفس مصدر TERMS.md و site/terms). */
fun termsText(): String = L(
    """شروط الاستخدام — Special notebook

آخر تحديث: 9 ديسمبر 2026
التطبيق: Special notebook (com.hamishnotes.app) · المطوّر: Hamish Studio · للتواصل: studio.hamish@gmail.com

1. القبول
بتثبيت التطبيق أو استخدامه فأنت توافق على هذه الشروط وعلى سياسة الخصوصية. إن لم توافق فلا تستخدم التطبيق.

2. التطبيق
التطبيق أداة لقراءة ملفات PDF والكتابة عليها وتنظيم المذاكرة، ويُقدَّم «كما هو» دون أي ضمان صريح أو ضمني، في حدود ما يسمح به القانون. لا يمس هذا حقوقك الإلزامية كمستهلك في بلدك.

3. ملفاتك
أنت مسؤول عن الملفات التي تفتحها في التطبيق وعن حقك في استخدامها (مثل المحاضرات والكتب والصور). لا يملك المطوّر أي حقوق على ملفاتك ولا يطّلع عليها.

4. تسجيل المحاضرات
إن سجّلت محاضرة أو حديثًا فأنت مسؤول عن الحصول على إذن من تسجّل لهم، وعن الالتزام بأنظمة جامعتك وقوانين بلدك.

5. الميزات التلقائية
الترجمة، وقراءة النص من الصفحات، وتحويل الكتابة اليدوية إلى نص، والملخصات تُنتج تلقائيًا وقد تحتوي أخطاء. لا تعتمد عليها وحدها في معلومات مهمة، وهي ليست استشارة مهنية أو طبية أو قانونية؛ راجع دائمًا المصدر الأصلي.

6. الحفظ والنسخ الاحتياطي
ملفاتك وملاحظاتك محفوظة على جهازك. أنت مسؤول عن عمل نسخ احتياطية منها؛ قد تضيع عند حذف التطبيق أو تعطل الجهاز.

7. Special notebook Premium
• Premium اشتراك سنوي اختياري يُباع عبر Google Play. المزايا المجانية تبقى مجانية.
• يظهر السعر ومدة الفوترة والتجربة المجانية بعملتك في Google Play قبل أن تؤكد، ويُخصم المبلغ من حسابك في Google Play.
• للمشتركين الجدد تجربة مجانية 7 أيام، مرة واحدة لكل حساب. ألغِ قبل انتهائها حتى لا يُخصم أي مبلغ.
• يتجدد الاشتراك تلقائيًا كل سنة ما لم تلغِه. يمكنك الإلغاء في أي وقت من Google Play ← الدفعات والاشتراكات ← الاشتراكات، وتبقى المزايا حتى نهاية المدة المدفوعة. حذف التطبيق لا يلغي الاشتراك.
• طلبات الاسترداد تخضع لسياسة الاسترداد في Google Play، دون انتقاص من حقوقك القانونية.
• Premium مرتبط بحسابك، ويحتاج اتصالًا بالإنترنت من حين لآخر للتحقق منه.
• نواصل تحسين التطبيق. لن نزيل ميزة أساسية من Premium خلال مدة دفعت مقابلها؛ وإن تعذّر تجنّب تغيير كبير أخبرناك مسبقًا ويمكنك الإلغاء. تغيّر السعر يُبلغك به Google Play مسبقًا وفق قواعده.

8. الاستخدام المقبول
لا يجوز تعديل التطبيق أو تفكيكه أو إعادة توزيعه، ولا التحايل على الاشتراك أو فحص السلامة، ولا استخدامه في أي أمر مخالف للقانون. قد نوقف Premium أو الحساب إن حدث ذلك.

9. الملكية
التطبيق واسمه وشعاره وتصميمه ملك للمطوّر. وما تكتبه وتضيفه ملك لك.

10. حسابك
يمكنك حذف حسابك في أي وقت من الإعدادات ← الحساب ← حذف حسابي. حذف الحساب يلغي تجديد اشتراكك أيضًا.

11. مكوّنات الأطراف الأخرى
يستخدم التطبيق مكوّنات مفتوحة المصدر وخدمات Google ML Kit وفق تراخيصها وشروطها (انظر «تراخيص المكتبات المفتوحة» في التطبيق). وتسري شروط Google Play على المشتريات.${gemmaNote()}

12. المسؤولية
في حدود ما يسمح به القانون، لا يتحمل المطوّر مسؤولية الخسائر غير المباشرة أو فقدان البيانات الناتج عن استخدام التطبيق. ولا يستثني هذا أي مسؤولية لا يجوز استثناؤها قانونًا.

13. القانون الحاكم
تخضع هذه الشروط لقوانين ليبيا، دون حرمانك من حماية المستهلك الإلزامية في بلد إقامتك. ونسعى أولًا لحل أي خلاف وديًا عبر البريد.

14. التغييرات
قد نحدّث هذه الشروط، ونخبرك داخل التطبيق بالتغييرات المهمة قبل سريانها؛ واستمرارك في الاستخدام بعدها يعني قبولك لها.

15. التواصل
Hamish Studio · studio.hamish@gmail.com""",
    """Terms of Use — Special notebook

Last updated: December 9, 2026
App: Special notebook (com.hamishnotes.app) · Developer: Hamish Studio · Contact: studio.hamish@gmail.com

1. Acceptance
By installing or using the app you agree to these terms and to the Privacy Policy. If you do not agree, do not use the app.

2. The app
The app is a tool for reading and annotating PDF files and organizing study. It is provided "as is", without warranty of any kind, express or implied, to the extent permitted by law. This does not affect your mandatory consumer rights in your country.

3. Your files
You are responsible for the files you open in the app and for your right to use them (such as lectures, books and images). The developer has no rights to your files and never sees them.

4. Lecture recording
If you record a lecture or conversation, you are responsible for getting permission from the people you record and for following your university's rules and the law in your country.

5. Automatic features
Translation, page text reading, handwriting-to-text and summaries are produced automatically and may contain errors. Do not rely on them alone for important information, and they are not professional, medical or legal advice; always check the original source.

6. Storage and backup
Your files and notes are stored on your device. You are responsible for backing them up; they may be lost if the app is uninstalled or the device fails.

7. Special notebook Premium
• Premium is an optional yearly subscription sold through Google Play. The free features stay free.
• The price, billing period and free trial are shown in your currency in Google Play before you confirm, and are charged to your Google Play account.
• New subscribers get a 7-day free trial, once per account. Cancel before it ends to avoid being charged.
• The subscription renews automatically every year unless you cancel. Cancel anytime in Google Play → Payments & subscriptions → Subscriptions; Premium stays active until the end of the paid period. Uninstalling the app does not cancel the subscription.
• Refunds follow the Google Play refund policy, without limiting your legal rights.
• Premium is tied to your account and needs an internet connection from time to time to verify it.
• We keep improving the app. We will not remove a core Premium feature during a period you have paid for; if a major change is unavoidable, we will tell you in advance and you may cancel. Price changes are notified by Google Play in advance under its rules.

8. Acceptable use
You may not modify, reverse engineer or redistribute the app, circumvent the subscription or the integrity check, or use the app for anything unlawful. We may suspend Premium or the account if you do.

9. Ownership
The app, its name, logo and design belong to the developer. What you write and add is yours.

10. Your account
You can delete your account anytime in Settings → Account → Delete my account. Deleting your account also cancels your subscription renewal.

11. Third-party components
The app uses open-source components and Google ML Kit under their licenses and terms (see "Open-source licenses" in the app). Google Play's terms apply to purchases.${gemmaNote()}

12. Liability
To the extent permitted by law, the developer is not liable for indirect loss or data loss resulting from use of the app. This does not exclude any liability that cannot be excluded by law.

13. Governing law
These terms are governed by the laws of Libya, without depriving you of the mandatory consumer protections of your country of residence. We will first try to resolve any dispute amicably by email.

14. Changes
We may update these terms. We will tell you in the app about important changes before they take effect; continuing to use the app afterwards means you accept them.

15. Contact
Hamish Studio · studio.hamish@gmail.com"""
)

@Composable
fun TermsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("شروط الاستخدام", "Terms of use")) },
        text = {
            Text(termsText(), fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("إغلاق", "Close")) } }
    )
}

/**
 * تنبيه «حدّثنا سياسة الخصوصية وشروط الاستخدام» (وعد في السياسة والشروط: نبلغك داخل التطبيق بالتغييرات الجوهرية).
 * عند أي تغيير جوهري في privacyText أو termsText: غيّر VERSION إلى تاريخ التحديث، فيظهر التنبيه مرة واحدة لمن ثبّت نسخة أقدم.
 * التثبيت الجديد يحفظ النسخة الحالية دون تنبيه.
 */
object PolicyNotice {
    const val VERSION = "2026-12-09"
    var pending by mutableStateOf(false); private set
    private var sp: android.content.SharedPreferences? = null

    fun init(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("policy_notice", android.content.Context.MODE_PRIVATE)
        sp = p
        val seen = p.getString("seen", null)
        if (seen == null) p.edit().putString("seen", VERSION).apply() else pending = seen != VERSION
    }

    fun ack() {
        sp?.edit()?.putString("seen", VERSION)?.apply()
        pending = false
    }
}

@Composable
fun PolicyUpdateNotice() {
    if (!PolicyNotice.pending) return
    var privacyOpen by remember { mutableStateOf(false) }
    var termsOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(L("حدّثنا سياسة الخصوصية وشروط الاستخدام", "We updated our Privacy Policy and Terms")) },
        text = {
            Column {
                Text(
                    L("اطّلع على ما تغيّر. استمرارك في استخدام التطبيق بعد هذا التحديث يعني قبولك له.",
                        "Please review what changed. Continuing to use the app after this update means you accept it."),
                    fontSize = 14.sp, lineHeight = 21.sp
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { privacyOpen = true }) { Text(L("سياسة الخصوصية", "Privacy policy"), fontWeight = FontWeight.Bold) }
                TextButton(onClick = { termsOpen = true }) { Text(L("شروط الاستخدام", "Terms of use"), fontWeight = FontWeight.Bold) }
            }
        },
        confirmButton = { TextButton(onClick = { PolicyNotice.ack() }) { Text(L("حسنًا", "OK")) } }
    )
    if (privacyOpen) PrivacyDialog { privacyOpen = false }
    if (termsOpen) TermsDialog { termsOpen = false }
}
