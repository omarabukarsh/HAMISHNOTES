# قائمة مهام نشر Special notebook على Google Play

الحساب: **studio.hamish@gmail.com** · المطوّر: **Hamish Studio** · الحزمة: `com.hamishnotes.app`
التفاصيل الكاملة لكل خطوة: `supabase/README.md` (الخادم والحساب) و `STORE_LISTING.md` (نصوص المتجر ونموذج البيانات).

## 1. Google Cloud (بحساب studio.hamish@gmail.com)
- [ ] أنشئ مشروعًا جديدًا، وسجّل **Project number** (رقم).
- [ ] فعّل **Google Play Android Developer API** و **Play Integrity API**.
- [ ] Google Auth Platform ← Branding: الاسم `Special notebook`، بريد الدعم `studio.hamish@gmail.com`، رابط الخصوصية والشروط، النطاقات `openid` و `email` و `profile` فقط، ثم **Publish app**.
- [ ] Clients ← Web application: انسخ **Client ID** و **Client secret**.
- [ ] Clients ← Android (اسم الحزمة `com.hamishnotes.app`): عميل لكل بصمة SHA-1 (مفتاح الرفع، مفتاح Google من App signing، مفتاح التجربة).
- [ ] IAM ← Service Accounts: أنشئ حساب خدمة ومفتاح JSON (يستخدمه الخادم، و RevenueCat في القسم 6).
- [ ] Pub/Sub: موضوع `play-rtdn`، وامنح `google-play-developer-notifications@system.gserviceaccount.com` دور Pub/Sub Publisher. (إن استخدمت RevenueCat فاستخدم موضوعه بدلًا من هذا، انظر القسم 6.)

## 2. Supabase
- [ ] Authentication ← Providers ← Google: ضع **Client ID الجديد** و **Client secret الجديد**، واحذف القديم بعد التأكد أن الدخول يعمل.
- [ ] إن كان المشروع مسجّلًا بالحساب القديم: Organization ← Team ← ادعُ studio.hamish@gmail.com كـ Owner، ثم أزل القديم.
- [ ] Edge Functions ← Secrets: `GOOGLE_SERVICE_ACCOUNT_JSON` الجديد، و `ENTITLEMENT_PRIVATE_KEY`، و `ANDROID_PACKAGE`، و `PREMIUM_PRODUCT`، و `RTDN_SECRET`.
- [ ] SQL Editor: شغّل ملفات `supabase/migrations/` بالترتيب (منها حذف نتائج الفحص الفاشلة بعد 90 يومًا).
- [ ] انشر الدوال: `license` و `play-rtdn` و `delete-account` (الأوامر في `supabase/README.md`).

## 3. GitHub
- [ ] Settings ← Secrets ← Actions: حدّث `GOOGLE_WEB_CLIENT_ID`، وأضف `CLOUD_PROJECT_NUMBER`.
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
- [ ] App integrity: اربط مشروع Google Cloud الجديد بـ Play Integrity، وفعّل Automatic protection، وانسخ بصمة SHA-256 لمفتاح Google (← `PLAY_SIGNING_SHA256`).
- [ ] Monetize ← Subscriptions: المنتج `hamish_premium`، خطة `yearly` سنوية، عرض `free-trial-7d` للعملاء الجدد.
- [ ] Monetization setup ← Real-time developer notifications: اسم موضوع Pub/Sub (موضوعك أو موضوع RevenueCat، **واحد فقط**).
- [ ] Settings ← License testing: أضف بريدك وبريد المختبرين.

## 5. البناء والرفع
- [ ] أنشئ **مفتاح رفع** جديد خارج المستودع، واحفظ نسختين احتياطيتين، وفعّل Play App Signing.
- [ ] ابنِ `.aab` محليًا بالمتغيرات: `HAMISH_KEYSTORE_B64` و `HAMISH_KEYSTORE_PASSWORD` و `HAMISH_KEY_ALIAS` و `HAMISH_KEY_PASSWORD` و `PLAY_SIGNING_SHA256` و `GOOGLE_WEB_CLIENT_ID` و `CLOUD_PROJECT_NUMBER` (والبناء يرفض العمل دون الأخيرين).
- [ ] ارفع إلى **Internal testing**، وجرّب على جهاز حقيقي: تسجيل الدخول، والشراء بحساب مختبر، والاستعادة، وحذف الحساب، واختيار الصور.
- [ ] **App content**: سياسة الخصوصية، App access (الدخول اختياري)، Ads = No، Content rating، Target audience 13+، Data safety (الجدول في `STORE_LISTING.md`)، Advertising ID = No، Government/Financial/Health = No.
- [ ] Store listing: النصوص من `STORE_LISTING.md`، أيقونة 512×512، صورة 1024×500، لقطات من التطبيق فقط.
- [ ] الحسابات الشخصية الجديدة: **اختبار مغلق** مع مختبرين للمدة التي يطلبها Play Console قبل طلب الإنتاج.
- [ ] قبل الإطلاق التجاري: بحث عن العلامة التجارية «Special notebook» و «Hamish Studio»، ومراجعة محامٍ للسياسة والشروط (تذكر أن الشروط تجعل القانون الليبي هو الحاكم).

## 6. RevenueCat (إدارة الاشتراك)
> لم يُدمج في الكود بعد. عند دمجه يحل محل جزء من الخادم الحالي (`license` و `play-rtdn`)، لأن Google Play يقبل **موضوع إشعارات واحدًا فقط**.

**قرار أولًا:** RevenueCat يصبح مصدر الحقيقة للاشتراك؛ نبقي Play Integrity والقسيمة الموقّعة في دالة `license` لمكافحة القرصنة، لكنها تسأل RevenueCat بدل Google مباشرة.

**في لوحة RevenueCat:**
- [ ] أنشئ حسابًا بـ studio.hamish@gmail.com، ثم مشروعًا باسم Special notebook.
- [ ] أضف تطبيق **Google Play** باسم الحزمة `com.hamishnotes.app`.
- [ ] ارفع **JSON حساب الخدمة** (القسم 1)، وتأكد أن صلاحياته في Play Console مفعّلة (قد تستغرق حتى 36 ساعة لتعمل).
- [ ] Google developer notifications: انسخ موضوع Pub/Sub الذي يعطيك RevenueCat وضعه في Play Console ← Real-time developer notifications.
- [ ] Products: استورد `hamish_premium:yearly`.
- [ ] Entitlements: أنشئ `premium` واربطه بالمنتج.
- [ ] Offerings: `default` فيها حزمة سنوية `$rc_annual`.
- [ ] انسخ **Public SDK key** لأندرويد (يبدأ بـ `goog_`؛ عام ويُوضع في التطبيق) و **Secret API key** (يبدأ بـ `sk_`؛ سري، في أسرار Supabase فقط).
- [ ] Integrations ← Webhooks: رابط دالة في Supabase مع ترويسة Authorization سرية، لتحديث جدول `subscriptions` عند التجديد والإلغاء والاسترداد.

**في الكود (أستطيع تنفيذه لك عندما تجهز المفاتيح):**
- [ ] إضافة مكتبة `com.revenuecat.purchases:purchases` وإزالة `billingclient` المباشرة (RevenueCat يحملها بنفسه).
- [ ] `Purchases.configure(...)` بالمفتاح العام، و `appUserID` = معرّف المستخدم في Supabase (حتى يبقى الاشتراك مربوطًا بالحساب).
- [ ] شاشة Premium: الشراء والاستعادة عبر Offerings، مع إبقاء رسائل الخطأ الحالية.
- [ ] دالة `license`: تتحقق من `premium` عبر RevenueCat REST API بالمفتاح السري، ثم Play Integrity، ثم تصدر القسيمة.
- [ ] دالة webhook جديدة بدل `play-rtdn`.
- [ ] حذف الحساب: حذف العميل من RevenueCat أيضًا (`DELETE /subscribers/{id}`).
- [ ] متغيرات بناء جديدة: `REVENUECAT_API_KEY` (عام). سر جديد في Supabase: `REVENUECAT_SECRET_KEY` و `REVENUECAT_WEBHOOK_AUTH`.

**القانون والمتجر بعد دمجه:**
- [ ] أضف RevenueCat (الولايات المتحدة) إلى «الخدمات والجهات الأخرى» في سياسة الخصوصية (معرّف المستخدم، وسجل الشراء، ومعلومات الجهاز التقنية)، ثم انشر الموقع وارفع `PolicyNotice.VERSION`.
- [ ] حدّث نموذج Data safety: RevenueCat مزوّد خدمة (ليس مشاركة)، وراجع خانة Device or other IDs.
- [ ] وقّع اتفاقية معالجة البيانات (DPA) من إعدادات RevenueCat.
