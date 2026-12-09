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
    )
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

/** نص سياسة الخصوصية (يُولَّد من نفس مصدر PRIVACY_POLICY.md و site/privacy). */
fun privacyText(): String = L(
    """سياسة الخصوصية — Special notebook

آخر تحديث: 9 ديسمبر 2026
التطبيق: Special notebook (com.hamishnotes.app) · المطوّر: Hamish Studio · للتواصل: studiohamish@gmail.com

الخلاصة
• ملفاتك وملاحظاتك على جهازك فقط، ولا نرفعها ولا نطّلع عليها.
• نحفظ على خادمنا الحد الأدنى اللازم لحسابك واشتراكك فقط.
• لا إعلانات، ولا بيع للبيانات، ولا أدوات تتبّع أو تحليلات.
• يمكنك حذف حسابك وبياناته في أي وقت، من التطبيق أو من موقعنا.

1. ما يبقى على جهازك فقط
ملفات PDF، والكتابة، والتمييز، والملخصات، والبطاقات، والخرائط الذهنية، والتسجيلات الصوتية، والصور والملصقات التي تضيفها، وإحصاءات الدراسة، والإعدادات: كلها داخل التطبيق على جهازك ولا تُرسل إلينا.
إن فعّلت النسخ الاحتياطي في Android فقد ينسخ النظام بيانات التطبيق إلى حسابك في Google. هذا النسخ تتحكم فيه أنت وGoogle، ولا نصل إليه.

2. البيانات التي نجمعها ولماذا
• حساب Google (اختياري، ولازم فقط للاشتراك أو استعادته): البريد الإلكتروني والاسم ومعرّف حسابك في Google، لإنشاء حسابك وربط اشتراكك به.
• الاشتراك: رمز الشراء، والمنتج، والخطة، وحالتها، وتاريخ انتهائها، وفترة التجربة، للتحقق من اشتراكك وتفعيل Premium. لا نحصل على بيانات بطاقتك أبدًا، فالدفع تديره Google.
• معرّف الجهاز: رمز مشتق ومشفّر لا يكشف هويتك، لربط Premium بجهازك ومنع نسخه.
• فحص سلامة التطبيق (Google Play Integrity): يؤكد أن التطبيق نسخة أصلية من Google Play وأن الجهاز سليم. لا نحفظ نتيجته مع معرّف الجهاز المشفّر إلا إذا فشل، لمنع النسخ المعدّلة والاحتيال.
• سجلات تقنية: يحفظ مزوّد الخادم سجلات قصيرة المدة (مثل وقت الطلب وعنوان IP) للأمان وتشخيص الأعطال، ولا نستخدمها لتحديد موقعك أو تكوين ملف عنك.
نعالج هذه البيانات لتقديم الخدمة التي تطلبها (حسابك واشتراكك)، ولمصلحتنا المشروعة في منع الاحتيال.

3. الخدمات التي نستخدمها
• Supabase: الخادم وقاعدة البيانات، في فرانكفورت، ألمانيا (الاتحاد الأوروبي).
• Google: تسجيل الدخول بحساب Google، والدفع عبر Google Play، وPlay Integrity، وفق سياسة خصوصية Google: https://policies.google.com/privacy
• Google ML Kit: قراءة النص والترجمة وتحويل الكتابة إلى نص تعمل على جهازك، ولا يُرسل محتوى ملفاتك. تُنزَّل حزم اللغات من Google مرة واحدة، وترسل المكتبة إلى Google بيانات تشخيصية تقنية لا تحدد هويتك (https://developers.google.com/ml-kit/android-data-disclosure).
يعالج هؤلاء المزوّدون البيانات نيابة عنا فقط. لا نبيع بياناتك ولا نشاركها مع المعلنين أو غيرهم، إلا إذا ألزمنا القانون بذلك.

4. الأذونات
• الميكروفون: فقط عند تسجيل المحاضرة، والتسجيل يبقى على جهازك.
• الإشعارات: فقط لتذكير المذاكرة اليومي الاختياري.
• الصور: في Android 13 فأحدث تختار الصور بمنتقي الصور من النظام، ولا يقرأ التطبيق إلا الصور التي تختارها. في Android 12 فأقدم يطلب التطبيق إذن التخزين ليعرض صورك داخله. الصور لا تُرفع أبدًا.
• البصمة أو قفل الجهاز: يتحقق منها نظام Android عند فتح مستند مقفل، ولا نحصل على بصمتك. الرمز السري محفوظ مشفّرًا على جهازك.
• الإنترنت: فقط للحساب والاشتراك وتنزيل حزم اللغات.

5. مدة الحفظ والحذف
• نحفظ بيانات الحساب والاشتراك وفحص السلامة حتى تحذف حسابك.
• احذف حسابك من التطبيق (الإعدادات ← الحساب ← حذف حسابي) فيُحذف فورًا، أو اطلب الحذف بالبريد من عنوان حسابك فننفّذه خلال 7 أيام. صفحة الحذف: https://omarabukarsh.github.io/hamishnotes-site/delete/
• حذف الحساب يحذف حسابك وبيانات اشتراكك وسجلات الفحص من خادمنا، ويلغي تجديد اشتراكك في Google Play. تحتفظ Google بفواتير الشراء وفق سياستها.
• سجلات الخادم يحذفها المزوّد تلقائيًا بعد مدة قصيرة.
• حذف التطبيق يحذف الملفات والملاحظات المحفوظة فيه على جهازك.

6. الأمان
اتصال مشفّر (HTTPS)، ووصول مقيّد لقاعدة البيانات فلا يصل كل مستخدم إلا إلى بياناته، وتفعيل Premium موقّع رقميًا.

7. حقوقك
يمكنك طلب الاطلاع على بياناتك أو تصحيحها أو تصديرها أو حذفها، أو الاعتراض على استخدامها، بمراسلتنا على studiohamish@gmail.com. نرد خلال 30 يومًا. إن كنت في الاتحاد الأوروبي أو المملكة المتحدة فيمكنك أيضًا تقديم شكوى إلى هيئة حماية البيانات لديك.

8. الأطفال
Special notebook أداة دراسة عامة، غير موجّهة للأطفال دون 13 عامًا. لا نجمع عن علم بيانات أطفال دون 13 عامًا؛ إن علمت أن طفلًا أنشأ حسابًا فراسلنا لنحذفه.

9. التغييرات
قد نحدّث هذه السياسة عند تغيّر التطبيق، ونغيّر تاريخ «آخر تحديث» أعلاها. وفي التغييرات المهمة نخبرك داخل التطبيق أيضًا.

10. التواصل
Hamish Studio · studiohamish@gmail.com""",
    """Privacy Policy — Special notebook

Last updated: December 9, 2026
App: Special notebook (com.hamishnotes.app) · Developer: Hamish Studio · Contact: studiohamish@gmail.com

Summary
• Your files and notes stay on your device. We never upload or see them.
• Our server keeps only the minimum needed for your account and subscription.
• No ads, no selling of data, no tracking or analytics tools.
• You can delete your account and its data at any time, in the app or on our website.

1. What stays on your device only
PDFs, handwriting, highlights, summaries, cards, mind maps, audio recordings, photos and stickers you add, study stats and settings are stored inside the app on your device and are never sent to us.
If you turned on Android device backup, Android may copy app data to your own Google account. That backup is controlled by you and Google; we have no access to it.

2. Data we collect and why
• Google account (optional, needed only to subscribe or restore a subscription): email address, name and Google account identifier, to create your account and link your subscription to it.
• Subscription: purchase token, product, plan, status, expiry date and free-trial state, to verify your subscription and unlock Premium. We never receive your card details; Google handles payment.
• Device identifier: a hashed code that does not reveal who you are, to bind Premium to your device and prevent copying.
• App integrity check (Google Play Integrity): confirms the app is the genuine copy from Google Play and the device is not compromised. Only if the check fails do we store its result with the hashed device identifier, to prevent modified copies and fraud.
• Technical logs: our hosting provider keeps short-lived logs (such as request time and IP address) for security and troubleshooting. We do not use them to locate or profile you.
We process this data to provide the service you ask for (your account and subscription) and for our legitimate interest in preventing fraud.

3. Services we use
• Supabase: server and database, in Frankfurt, Germany (EU).
• Google: Google sign-in, Google Play billing and Play Integrity, under the Google Privacy Policy: https://policies.google.com/privacy
• Google ML Kit: page text reading, translation and handwriting-to-text run on your device; the content of your files is not sent. Language packs are downloaded from Google once, and the library sends Google technical diagnostics that do not identify you (https://developers.google.com/ml-kit/android-data-disclosure).
These providers process data only on our behalf. We do not sell your data or share it with advertisers or anyone else, except where the law requires it.

4. Permissions
• Microphone: only when you use lecture recording; recordings stay on your device.
• Notifications: only for the optional daily study reminder.
• Photos: on Android 13 and newer you choose photos with the system photo picker, and the app can read only the photos you pick. On Android 12 and older the app asks for storage access to show your photos inside the app. Photos are never uploaded.
• Fingerprint or device lock: Android verifies you when you open a locked document; the app never receives your fingerprint. The PIN is stored hashed on your device.
• Internet: only for your account, subscription and language-pack downloads.

5. Retention and deletion
• Account, subscription and integrity-check data are kept until you delete your account.
• Delete your account in the app (Settings → Account → Delete my account), which takes effect immediately, or by email request from the account's address, which we complete within 7 days. Web page: https://omarabukarsh.github.io/hamishnotes-site/delete/
• Deleting your account deletes your account, subscription data and integrity records from our server and cancels your Google Play renewal. Google keeps purchase receipts under its own policy.
• Hosting logs are deleted automatically by the provider after a short period.
• Uninstalling the app deletes the files and notes stored in it on your device.

6. Security
Encrypted connections (HTTPS), database access restricted so each user can reach only their own data, and digitally signed Premium activation.

7. Your rights
You can ask to access, correct, export or delete your data, or object to how we use it, by emailing studiohamish@gmail.com. We answer within 30 days. If you are in the EU/EEA or the UK you can also complain to your data protection authority.

8. Children
Special notebook is a general study tool and is not directed at children under 13. We do not knowingly collect data from children under 13; if you believe a child has created an account, contact us and we will delete it.

9. Changes
We may update this policy when the app changes, and will update the "Last updated" date above. For significant changes we will also tell you in the app.

10. Contact
Hamish Studio · studiohamish@gmail.com"""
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
التطبيق: Special notebook (com.hamishnotes.app) · المطوّر: Hamish Studio · للتواصل: studiohamish@gmail.com

1. القبول
بتثبيت التطبيق أو استخدامه فأنت توافق على هذه الشروط وعلى سياسة الخصوصية. إن لم توافق فلا تستخدم التطبيق.

2. التطبيق
التطبيق أداة لقراءة ملفات PDF والكتابة عليها وتنظيم المذاكرة، ويُقدَّم «كما هو» دون أي ضمان صريح أو ضمني.

3. ملفاتك
أنت مسؤول عن الملفات التي تفتحها في التطبيق وعن حقك في استخدامها (مثل المحاضرات والكتب). لا يملك المطوّر أي حقوق على ملفاتك ولا يطّلع عليها.

4. الميزات التلقائية
الترجمة، وقراءة النص من الصفحات، وتحويل الكتابة اليدوية إلى نص، والملخصات تُنتج تلقائيًا وقد تحتوي أخطاء. لا تعتمد عليها وحدها في معلومات مهمة، وهي ليست استشارة مهنية أو طبية أو قانونية؛ راجع دائمًا المصدر الأصلي.

5. الحفظ والنسخ الاحتياطي
ملفاتك وملاحظاتك محفوظة على جهازك فقط. أنت مسؤول عن عمل نسخ احتياطية منها؛ قد تضيع عند حذف التطبيق أو تعطل الجهاز.

6. Special notebook Premium
• Premium اشتراك سنوي اختياري يُباع عبر Google Play. المزايا المجانية تبقى مجانية.
• يظهر السعر ومدة الفوترة وأي تجربة مجانية بعملتك في Google Play قبل أن تؤكد، ويُخصم المبلغ من حسابك في Google Play.
• للمشتركين الجدد تجربة مجانية 7 أيام، مرة واحدة لكل حساب. ألغِ قبل انتهائها حتى لا يُخصم أي مبلغ.
• يتجدد الاشتراك تلقائيًا كل سنة ما لم تلغِه. يمكنك الإلغاء في أي وقت من Google Play ← الدفعات والاشتراكات ← الاشتراكات، وتبقى المزايا حتى نهاية المدة المدفوعة. حذف التطبيق لا يلغي الاشتراك.
• طلبات الاسترداد تخضع لسياسة الاسترداد في Google Play.
• Premium مرتبط بحسابك، ويحتاج اتصالًا بالإنترنت من حين لآخر للتحقق منه.
• قد نضيف مزايا أو نعدّلها مع تطوير التطبيق. إن تغيّر السعر يخبرك Google Play مسبقًا وفق قواعده.

7. الاستخدام المقبول
لا تعدّل التطبيق أو تعيد توزيعه أو تفك شيفرته للتحايل على الاشتراك أو فحوص الأمان، ولا تستخدمه في أي أمر مخالف للقانون. قد نوقف Premium عند استخدام نسخة معدّلة من التطبيق أو أي تحايل على الاشتراك.

8. حسابك
يمكنك حذف حسابك في أي وقت من الإعدادات ← الحساب ← حذف حسابي. حذف الحساب يلغي تجديد اشتراكك أيضًا.

9. مكوّنات الأطراف الأخرى
يستخدم التطبيق مكوّنات مفتوحة المصدر وخدمات Google ML Kit وفق تراخيصها وشروطها (انظر «تراخيص المكتبات المفتوحة» في التطبيق). وتسري شروط Google Play على المشتريات.

10. المسؤولية
في حدود ما يسمح به القانون، لا يتحمل المطوّر مسؤولية أي خسارة غير مباشرة أو فقدان بيانات ينتج عن استخدام التطبيق. لا شيء في هذه الشروط ينتقص من حقوقك بموجب قوانين حماية المستهلك.

11. التغييرات
قد نحدّث هذه الشروط؛ نغيّر التاريخ أعلاها ونخبرك داخل التطبيق بالتغييرات المهمة. استمرارك في استخدام التطبيق يعني قبولك للنسخة الأحدث.

12. التواصل
Hamish Studio · studiohamish@gmail.com""",
    """Terms of Use — Special notebook

Last updated: December 9, 2026
App: Special notebook (com.hamishnotes.app) · Developer: Hamish Studio · Contact: studiohamish@gmail.com

1. Acceptance
By installing or using the app you agree to these terms and to the Privacy Policy. If you do not agree, do not use the app.

2. The app
The app is a tool for reading and annotating PDF files and organizing study. It is provided "as is", without warranty of any kind, express or implied.

3. Your files
You are responsible for the files you open in the app and for your right to use them (such as lectures and books). The developer has no rights to your files and never sees them.

4. Automatic features
Translation, page text reading, handwriting-to-text and summaries are produced automatically and may contain errors. Do not rely on them alone for important information, and they are not professional, medical or legal advice; always check the original source.

5. Storage and backup
Your files and notes are stored on your device only. You are responsible for backing them up; they may be lost if the app is uninstalled or the device fails.

6. Special notebook Premium
• Premium is an optional yearly subscription sold through Google Play. The free features stay free.
• The price, billing period and any free trial are shown in your currency in Google Play before you confirm, and are charged to your Google Play account.
• New subscribers get a 7-day free trial, once per account. Cancel before it ends to avoid being charged.
• The subscription renews automatically every year unless you cancel. Cancel anytime in Google Play → Payments & subscriptions → Subscriptions; Premium stays active until the end of the paid period. Uninstalling the app does not cancel the subscription.
• Refunds follow the Google Play refund policy.
• Premium is tied to your account and needs an internet connection from time to time to verify it.
• We may add or change features as the app evolves. If a price changes, Google Play notifies you in advance as its rules require.

7. Acceptable use
Do not modify, redistribute or reverse engineer the app to bypass the subscription or its security checks, and do not use it for anything unlawful. We may suspend Premium when a modified copy of the app or any circumvention of the subscription is used.

8. Your account
You can delete your account anytime in Settings → Account → Delete my account. Deleting your account also cancels your subscription renewal.

9. Third-party components
The app uses open-source components and Google ML Kit under their licenses and terms (see "Open-source licenses" in the app). Google Play's terms apply to purchases.

10. Liability
To the extent permitted by law, the developer is not liable for any indirect loss, or for loss of data, resulting from use of the app. Nothing in these terms limits rights you have under consumer protection law.

11. Changes
We may update these terms; we will change the date above and tell you in the app about significant changes. Continuing to use the app means you accept the latest version.

12. Contact
Hamish Studio · studiohamish@gmail.com"""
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
