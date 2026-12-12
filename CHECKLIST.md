# قائمة مهام نشر Special notebook على Google Play

الحساب: **studio.hamish@gmail.com** · المطوّر: **Hamish Studio** · الحزمة: `com.hamishnotes.app`
التفاصيل الكاملة لكل خطوة: `supabase/README.md` (الخادم والحساب) و `STORE_LISTING.md` (نصوص المتجر ونموذج البيانات).

## الإطلاق المجاني (الإصدار الحالي) ومفتاح التشغيل عن بُعد
> نسخة المتجر تبدأ مجانية بالكامل: كل المزايا مفتوحة، ولا شاشة اشتراك، ولا اتصال بـ RevenueCat.
> تقرأ عند كل فتح **مفتاح التشغيل** من Supabase (جدول `app_config`، الصف `subscriptions`). تشغيله يفعّل الاشتراك عند الجميع **دون تحديث**.
> **هدية الأوائل:** أول 1000 حساب Google سُجّلت في التطبيق قبل أول تشغيل (بترتيب التسجيل) يبقى Premium مجانًا للأبد (من الخادم، مع فحص Play Integrity).
> من لم يسجّل الدخول قبل التشغيل لا يُعدّ من الأوائل: شجّع المستخدمين على تسجيل الدخول قبل الموعد.

**الآن:**
- [ ] Supabase ← SQL Editor: شغّل `supabase/migrations/20261210120000_app_config.sql` (ينشئ المفتاح، وقيمته «متوقف»).
- [x] انشر دالة `license` من جديد (فيها هدية الأوائل).
- [ ] شغّل `supabase/migrations/20261210180000_founders_limit.sql` في SQL Editor (حدّ 1000 للأوائل).
- [ ] GitHub ← Secrets: أضف `REVENUECAT_API_KEY` = مفتاح `goog_` (موجود في نسخة 1000 الحالية).
- [ ] Play Console: التطبيق **Free**، و In-app purchases = **No**، ولا «Purchase history» في Data safety؛ *Device or other IDs* لـ ML Kit فقط.
- [ ] صفة التاجر: «لست تاجرًا» ما دمت لا تبيع.

**يوم تشغيل الاشتراك (بالترتيب):**
- [ ] حساب التاجر جاهز، ومنتج الاشتراك `hamish_premium` (`yearly`) منشأ ومفعّل في Play Console.
- [ ] RevenueCat: القسم 7 كاملًا (ملف JSON، المنتج، `premium`، `default`، Paywall منشورة، webhook، `REVENUECAT_SECRET_KEY` في Supabase).
- [ ] Play Console: In-app purchases = **Yes**، وحدّث Data safety (Purchase history + RevenueCat)، والوصف ليذكر Premium، وصفة التاجر.
- [ ] Supabase ← SQL Editor:
  `update public.app_config set value = value || '{"enabled": true}' where key = 'subscriptions';`
  (يُسجَّل وقت أول تشغيل تلقائيًا؛ أول 1000 حساب أقدم منه هم «الأوائل»، وتُحفظ قائمتهم مرة واحدة في جدول founders.)
- [ ] للإيقاف (إن احتجت): نفس الأمر مع `false`. الأوائل يبقون هم أنفسهم.
- [ ] لاحقًا، في تحديث عادي: ابنِ بـ `FREE_LAUNCH=false` فيعمل الاشتراك من أول فتح دون الاعتماد على المفتاح.

## 1. Google Cloud (المشروع الحالي 769777388576)
- [x] أُبقي المشروع القديم، ومالكه الآن studio.hamish@gmail.com. رقمه مكتوب في الكود، ومعرّف العميل والسر لا يتغيران.
- [ ] تأكد أن **Google Play Android Developer API** و **Play Integrity API** مفعّلتان.
- [ ] Google Auth Platform ← Branding: الاسم `Special notebook`، بريد الدعم `studio.hamish@gmail.com`، رابط الخصوصية والشروط، النطاقات `openid` و `email` و `profile` فقط، والحالة **In production**.
- [ ] Clients ← Android (اسم الحزمة `com.hamishnotes.app`): أضف عميلًا لبصمة SHA-1 لمفتاح الرفع الجديد، ولمفتاح Google من App signing (بعد أول رفع). عميل مفتاح التجربة موجود.
- [ ] IAM ← Service Accounts: حساب الخدمة الموجود ومفتاحه (يستخدمه الخادم، و RevenueCat في القسم 7).
- [ ] Pub/Sub: موضوع `play-rtdn`، وامنح `google-play-developer-notifications@system.gserviceaccount.com` دور Pub/Sub Publisher. (إن استخدمت RevenueCat فاستخدم موضوعه بدلًا من هذا، انظر القسم 7.)

## 2. Supabase (باقٍ كما هو)
- [x] Authentication ← Providers ← Google: نفس معرّف العميل والسر، لا تغيير.
- [ ] (اختياري) Organization ← Team: ادعُ studio.hamish@gmail.com بصلاحية Owner.
- [ ] Edge Functions ← Secrets: `ENTITLEMENT_PRIVATE_KEY`، و `ANDROID_PACKAGE`، و `PREMIUM_PRODUCT`، و `RTDN_SECRET`، و `GOOGLE_SERVICE_ACCOUNT_JSON` (حساب الخدمة الموجود).
- [ ] SQL Editor: شغّل ملفات `supabase/migrations/` التي لم تُشغَّل بعد، بالترتيب (منها حذف نتائج الفحص الفاشلة بعد 90 يومًا).
- [x] انشر الدوال الأربع: يكفي سر `SUPABASE_ACCESS_TOKEN` في GitHub، وسير العمل "Deploy Supabase functions" ينشرها تلقائيًا عند كل تعديل عليها.

## 3. GitHub
- [ ] Settings ← Secrets ← Actions: `GOOGLE_WEB_CLIENT_ID` (موجود)، ومفاتيح الرفع (القسم 5)، و `REVENUECAT_API_KEY` (القسم 7، بعد أول رفع).
- [x] مستودع الكود `HAMISHNOTES` خاص الآن، ولا أسرار في تاريخه. البناء يحتفظ بآخر نسخة APK فقط (3 أيام) كي لا تمتلئ مساحة 500 MB.
- [ ] أبقِ مستودع `hamishnotes-site` **عامًا**: روابط الخصوصية والشروط والحذف يجب أن تفتح للجميع (شرط Google).
- [x] الموقع العام (`hamishnotes-site`) محدّث: الخصوصية، والشروط، وحذف الحساب. تأكد أن الروابط تفتح:
  - https://omarabukarsh.github.io/hamishnotes-site/privacy/
  - https://omarabukarsh.github.io/hamishnotes-site/terms/
  - https://omarabukarsh.github.io/hamishnotes-site/delete/

## 4. Play Console (حساب مطوّر studio.hamish@gmail.com)
- [ ] أنشئ حساب المطوّر (25$ مرة واحدة)، ووثّق هويتك، واسم المطوّر **Hamish Studio**.
- [ ] Payments profile (حساب تاجر) وحساب بنكي يستقبل تحويلات دولية بالدولار.
- [ ] **صفة التاجر (Trader status)**: بيع اشتراك = تاجر؛ جهّز عنوانًا وهاتفًا يظهران لمستخدمي الاتحاد الأوروبي.
- [ ] أنشئ التطبيق باسم **Special notebook**.
- [ ] Users and permissions: ادعُ بريد حساب الخدمة بصلاحيتي *View financial data* و *Manage orders and subscriptions* (وأضف *View app information* إن استخدمت RevenueCat).
- [ ] App integrity: اربط مشروع Google Cloud (769777388576) بـ Play Integrity، وفعّل Automatic protection، وانسخ بصمة SHA-256 لمفتاح Google (← `PLAY_SIGNING_SHA256`).
- [ ] Monetize ← Subscriptions: المنتج `hamish_premium`، خطة `yearly` سنوية، عرض `free-trial-7d` للعملاء الجدد.
- [ ] Monetization setup ← Real-time developer notifications: اسم موضوع Pub/Sub (موضوعك أو موضوع RevenueCat، **واحد فقط**).
- [ ] Settings ← License testing: أضف بريدك وبريد المختبرين.

## 5. صيغة التقديم: Android App Bundle (`.aab`)
Google Play لا يقبل APK للتطبيقات الجديدة؛ المطلوب ملف **`.aab` موقّع بمفتاح الرفع**، ثم يوقّع Google النسخ النهائية بمفتاحه (Play App Signing).
ما يحقّقه المشروع الآن من شروط الصيغة:
- [x] `targetSdk 36` (الشرط منذ أغسطس 2026: 35 أو أحدث) و `minSdk 26`.
- [x] دعم صفحات الذاكرة 16 KB (AGP 8.13، و ML Kit حبر 19.0.0).
- [x] R8 (تصغير وتعتيم) مفعّل، وملف `mapping.txt` يخرج مع كل بناء.
- [x] لا أذونات حساسة (لا صور، لا موقع، لا SMS)، ولا معرّف إعلانات.
- [x] سير عمل جاهز: GitHub ← Actions ← **Play Store bundle (AAB)** ← Run workflow.
- [x] الحجم: نسخة التجربة الشاملة ~68MB؛ الـ AAB يقسّمها Google حسب الجهاز (الحد 200MB للتحميل الأساسي).

ما عليك:
- [x] أنشئ **مفتاح رفع** جديدًا (لا تستخدم `keystore/mynotes.jks`؛ هو للتجربة فقط):
  `keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000`
  واحفظه مع كلمة المرور في مكانين آمنين. فقدانه يعني طلب إعادة تعيين من Google.
- [x] حوّله إلى base64 (`base64 -w0 upload.jks`) وضعه مع كلمات المرور في أسرار GitHub:
  `HAMISH_KEYSTORE_B64` و `HAMISH_KEYSTORE_PASSWORD` و `HAMISH_KEY_ALIAS` (= `upload`) و `HAMISH_KEY_PASSWORD`.
- [ ] **أول رفع:** شغّل سير العمل بـ `version_code` = 1000 و `first_upload` = ✓ (بصمة مفتاح Google لا تُعرف قبل أول رفع).
  طرق التشغيل: Actions ← Play Store bundle (AAB) ← Run workflow (بعد دمج الملف في `main`)، أو وسم `play-1000-first`، أو commit على `google-play-app` رسالته فيها `[play-bundle 1000 first]` (وبعدها `[play-bundle 1001]`...).
- [ ] ارفع `app-release.aab` إلى **Internal testing**، ووافق على Play App Signing، وارفع `mapping.txt` لنفس الإصدار.
- [ ] من Play Console ← Test and release ← App integrity ← App signing: انسخ **SHA-256** لمفتاح Google ← سر `PLAY_SIGNING_SHA256`، و **SHA-1** للمفتاحين (Google والرفع) ← عملاء Android في Google Cloud (القسم 1).
- [ ] **كل رفع بعده:** `first_upload` = ✗، و `version_code` أكبر من السابق (1001، 1002...)، و `version_name` الجديد (1.0.1...).
- [ ] جرّب نسخة Internal testing على جهاز حقيقي من المتجر: تسجيل الدخول، والشراء بحساب مختبر، والاستعادة، وحذف الحساب، واختيار الصور، وتسجيل المحاضرة.

## 6. المراجعة والنشر
- [ ] **App content**: سياسة الخصوصية، App access (الدخول اختياري)، Ads = No، Content rating، Target audience 13+، Data safety (الجدول في `STORE_LISTING.md`)، Advertising ID = No، Government/Financial/Health = No.
- [ ] Store listing: النصوص من `STORE_LISTING.md`، أيقونة 512×512 PNG، صورة 1024×500، لقطتان على الأقل من التطبيق فقط (هاتف، ويُفضَّل جهاز لوحي 7 و 10 بوصات لأن التطبيق للكتابة بالقلم).
- [ ] الحسابات الشخصية الجديدة: **اختبار مغلق** مع مختبرين للمدة التي يطلبها Play Console قبل طلب الإنتاج.
- [ ] قبل الإطلاق التجاري: بحث عن العلامة التجارية «Special notebook» و «Hamish Studio»، ومراجعة محامٍ للسياسة والشروط (تذكر أن الشروط تجعل القانون الليبي هو الحاكم).

## 7. RevenueCat (إدارة الاشتراك)
> **الكود مدمج** بـ RevenueCat 11.7.0 (`PlayBilling.kt`، و `RevenueCatUi.kt` لشاشة الاشتراك ومركز العملاء، و `supabase/functions/_shared/revenuecat.ts`، و `revenuecat-webhook`).
> بدون المفاتيح يبقى الخادم على التحقق المباشر من Google. أول نسخة متجر تُبنى دون مفتاح `goog_` (لأن منتج الاشتراك لا يُنشأ قبل أول رفع)، والاشتراك فيها غير متاح؛ أضف المفتاح قبل النسخة التالية.
> سياسة الخصوصية وصفحة الحذف ونموذج Data safety تذكر RevenueCat الآن.

**في لوحة RevenueCat:**
- [ ] أنشئ حسابًا بـ studio.hamish@gmail.com، ثم مشروعًا باسم Special notebook.
- [ ] أضف تطبيق **Google Play** باسم الحزمة `com.hamishnotes.app`.
- [ ] ارفع **JSON حساب الخدمة** (القسم 1)، وتأكد أن صلاحياته في Play Console مفعّلة: *View app information*، و *View financial data*، و *Manage orders and subscriptions* (قد تستغرق حتى 36 ساعة لتعمل).
- [ ] Google developer notifications: انسخ موضوع Pub/Sub الذي يعطيك RevenueCat وضعه في Play Console ← Real-time developer notifications (بدل موضوع `play-rtdn`).
- [ ] Products: استورد `hamish_premium` (الخطة `yearly`، فيظهر في RevenueCat باسم `hamish_premium:yearly`).
- [ ] **Test Store** (موجود تلقائيًا في المشروع): منتج سنوي بالمعرّف `yearly` (اسمه Yearly)، وأضفه أيضًا إلى `premium` و `default`. نسخ التجربة (APK من GitHub) تستخدم مفتاح Test Store `test_…` المكتوب في `app/build.gradle.kts`، فتعمل الشاشة والشراء التجريبي دون Google Play ودون دفع حقيقي.
- [ ] Entitlements: أنشئ **`premium`** (بهذا الاسم بالضبط) واربطه بالمنتج.
- [ ] Offerings: اجعل `default` هو **Current**، وفيه حزمة **Annual** (`$rc_annual`) للمنتج.
- [ ] **Paywalls**: أنشئ شاشة اشتراك لعرض `default` (اختر قالبًا، وأضف العربية والإنجليزية في Localization، واذكر التجربة المجانية والسعر والتجديد التلقائي وطريقة الإلغاء: شرط من Google)، ثم **Publish**. بدون شاشة منشورة يعرض التطبيق شاشة RevenueCat الافتراضية البسيطة.
- [ ] **Customer Center**: فعّله وأضف خيارات الإلغاء والاستعادة وبريد الدعم studio.hamish@gmail.com. يُفتح من الإعدادات ← الحساب ← «إدارة».
- [ ] Project settings ← Transfer/Restore behavior: اختر **إبقاء الشراء مع الحساب الأصلي** (لا ينتقل إلى حساب آخر).
- [ ] Integrations ← Webhooks: الرابط `https://<project>.supabase.co/functions/v1/revenuecat-webhook`، و Authorization header = قيمة السر `REVENUECAT_WEBHOOK_AUTH`.
- [ ] وقّع اتفاقية معالجة البيانات (DPA) من إعدادات الحساب.

**المفاتيح:**
- [ ] API keys ← **Public app-specific key** لتطبيق Google Play (يبدأ بـ `goog_`) ← سر GitHub `REVENUECAT_API_KEY` (وفي بيئتك إن بنيت محليًا). نسخة المتجر ترفض البناء بمفتاح `test_`: مشتريات Test Store ليست حقيقية ولا تُقبل في Google Play.
- [ ] API keys ← **Secret key v1** (يبدأ بـ `sk_`) ← سر Supabase `REVENUECAT_SECRET_KEY`. لا يوضع في التطبيق أو GitHub أبدًا.
- [ ] سر Supabase `REVENUECAT_WEBHOOK_AUTH`: سلسلة عشوائية طويلة (مثل `openssl rand -hex 32`).
- [x] انشر الدوال من جديد: `license` و `delete-account` و `revenuecat-webhook` (`--no-verify-jwt`).

**اختبار سريع بنسخة التجربة (Test Store):**
- [ ] ثبّت APK من GitHub Actions ← اضغط «اشترك»: تظهر شاشة RevenueCat ← اشترِ: تظهر نافذة Test Store، اختر نجاح الشراء ← يُفعّل Premium.
- [ ] الإعدادات ← الحساب ← «إدارة»: يفتح مركز العملاء.

**اختبار (Internal testing، بحساب License tester):**
- [ ] اشترِ: تظهر التجربة المجانية والسعر، ويُفعّل Premium، ويظهر العميل في RevenueCat ← Customers بمعرّف Supabase.
- [ ] احذف التطبيق وثبّته، وسجّل الدخول، ثم «استعادة الشراء»: يعود Premium.
- [ ] سجّل الدخول بحساب Google آخر على نفس الجهاز، ثم «استعادة»: تظهر رسالة «هذا الاشتراك مربوط بحساب آخر».
- [ ] ألغِ من Google Play ← الاشتراكات: يصل حدث CANCELLATION إلى الـ webhook (حتى ساعتين)، ويبقى Premium حتى نهاية المدة.
- [ ] احذف الحساب من التطبيق: يُلغى التجديد في Google Play، ويختفي العميل من RevenueCat.

**لاحقًا:**
- [ ] حدّث RevenueCat مع إصداراته الجديدة (المشروع الآن على 11.7.0 و Billing 9.1 و Kotlin 2.2).
