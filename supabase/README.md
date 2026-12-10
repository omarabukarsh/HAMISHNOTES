# خادم Special notebook: التحقق من الاشتراك ومكافحة القرصنة

> **حساب المطوّر:** نسخة Google Play مربوطة بحساب **studio.hamish@gmail.com** (المطوّر: Hamish Studio).
> كل ما في Google Cloud و Play Console يُنشأ تحت هذا الحساب. الحساب القديم (noteshamish@gmail.com) لم يعد مستخدمًا.
> خطوات النقل في القسم «0» أدناه.

## كيف يعمل

```
التطبيق ──(رمز الشراء + حكم Play Integrity + رمز دخول Supabase)──▶ license
                                                                    │
                    Google Play Developer API ◀── هل الاشتراك فعّال ومربوط بهذا الحساب؟
                    Play Integrity API        ◀── هل التطبيق أصلي ومن المتجر وعلى جهاز سليم؟
                                                                    │
التطبيق ◀──────────── قسيمة موقّعة ES256 (7 أيام دون إنترنت) ◀───────┘

Google Play ──(تجديد / إلغاء / استرداد)──▶ Pub/Sub ──▶ play-rtdn ──▶ جدول subscriptions
```

- **delete-account**: حذف الحساب من داخل التطبيق. يلغي تجديد الاشتراك في Google Play أولًا، ثم يحذف المستخدم مع صفوفه. إن فشل الإلغاء لا يُحذف شيء.
- **subscriptions**: جدول الاشتراكات. لا يكتب فيه إلا الخادم، والمستخدم يقرأ صفه فقط (RLS).
- **integrity_failures**: كل محاولة رُفضت (نسخة معدّلة، أو من خارج المتجر، أو جهاز مخترق، أو رمز شراء لحساب آخر). راجعه لترى حجم القرصنة. يُحذف منه تلقائيًا ما مضى عليه 90 يومًا (`20261119120000_integrity_retention.sql`، يحتاج إضافة pg_cron، ويفعّلها الملف نفسه)، كما تَعِد سياسة الخصوصية.
- **has_premium(uid)**: دالة جاهزة لسياسات RLS لاحقًا (مثل مزامنة سحابية للمشتركين فقط).

## الأسرار (Supabase ← Edge Functions ← Secrets)

لا يُكتب أي منها في المستودع.

| الاسم | القيمة |
|---|---|
| `GOOGLE_SERVICE_ACCOUNT_JSON` | ملف JSON لحساب الخدمة كاملًا (الخطوة 2 أدناه) |
| `ENTITLEMENT_PRIVATE_KEY` | المفتاح الخاص لتوقيع القسائم (من ملف الأسرار المرسل إليك) |
| `ANDROID_PACKAGE` | `com.hamishnotes.app` |
| `PREMIUM_PRODUCT` | `hamish_premium` |
| `RTDN_SECRET` | سلسلة عشوائية طويلة تضعها أيضًا في رابط Pub/Sub |
| `REVENUECAT_SECRET_KEY` | مفتاح RevenueCat السري (يبدأ بـ `sk_`). بوجوده تسأل `license` RevenueCat بدل Google |
| `REVENUECAT_WEBHOOK_AUTH` | سلسلة عشوائية طويلة؛ نفسها في RevenueCat ← Webhooks ← Authorization header |
| `REVENUECAT_ENTITLEMENT` | اختياري: معرّف الاستحقاق (الافتراضي `premium`) |
| `DEVICE_INTEGRITY` | اختياري: `device` (الافتراضي)، أو `basic` (أكثر تساهلًا)، أو `strong` |
| `GRANT_DAYS` | اختياري: أيام العمل دون إنترنت (الافتراضي 7) |

`SUPABASE_URL` و `SUPABASE_SERVICE_ROLE_KEY` يضيفهما Supabase تلقائيًا.

## خطوات الإعداد

### 0. الحساب والمشروع (تم)
مشروع Google Cloud الحالي (رقمه `769777388576`) باقٍ كما هو، ومالكه الآن **studio.hamish@gmail.com**
(الحساب القديم عضو فيه أيضًا). Supabase باقٍ كما هو. لا يوجد في المستودع أي سر؛ كلها في لوحات التحكم.

1. **Google Auth Platform ← Branding** في نفس المشروع: اسم التطبيق `Special notebook`، بريد الدعم `studio.hamish@gmail.com`،
   روابط الخصوصية والشروط من `site/`، والنطاقات `openid` و `email` و `profile` فقط. حالة النشر **In production**.
2. **عملاء Android** في نفس المشروع (الخطوة 7 أدناه): أضف بصمتي SHA-1 لمفتاح الرفع الجديد ولمفتاح Google (بعد أول رفع).
3. **Play Console الخاص بـ studio.hamish@gmail.com**: اربط هذا المشروع في App integrity، وادعُ حساب الخدمة الموجود (الخطوة 2).
4. معرّف العميل (`GOOGLE_WEB_CLIENT_ID` في GitHub) والـ client secret في Supabase يبقيان كما هما. إن ظهر السر في أي مكان:
   أنشئ سرًا جديدًا لنفس العميل في Google Cloud، وضعه في Supabase، ثم احذف القديم.
5. (اختياري) Supabase ← Organization ← Team: ادعُ studio.hamish@gmail.com بصلاحية Owner.

### 1. قاعدة البيانات
شغّل ملفات `migrations/` بالترتيب في SQL Editor، أو:
```bash
supabase db push
```

### مفتاح تشغيل الاشتراك وهدية الأوائل (`app_config`)
- الملف `migrations/20261210120000_app_config.sql` ينشئ جدول `app_config` (قراءة عامة، كتابة من اللوحة فقط) وصف `subscriptions` قيمته `{"enabled": false}`.
- نسخة المتجر (`FREE_LAUNCH`) تقرأه عند كل فتح: `false` ← كل شيء مجاني؛ `true` ← الاشتراك يعمل، دون تحديث التطبيق.
- أول تشغيل يكتب `since` تلقائيًا. دالة `license` تعطي أول 1000 حساب أُنشئت قبل `since` (جدول `founders`، والعدد من `founders_limit`) قسيمة Premium مجانية للأبد (`founder`)، مع بقاء شرط Play Integrity.
- التشغيل: `update public.app_config set value = value || '{"enabled": true}' where key = 'subscriptions';`

### 2. Google Cloud (المشروع 769777388576، مالكه studio.hamish@gmail.com)
1. فعّل **Google Play Android Developer API** و **Play Integrity API**.
2. IAM ← Service Accounts ← أنشئ حسابًا (مثل `hamish-play`)، ثم Keys ← Add key ← JSON.

### 3. Play Console
1. **Users and permissions**: ادعُ بريد حساب الخدمة، وامنحه صلاحيتي *View financial data* و *Manage orders and subscriptions*.
2. **Monetize ← Subscriptions**: أنشئ المنتج `hamish_premium`، ثم:
   - خطة أساسية `yearly`: تجديد تلقائي سنوي، بسعر 4$.
   - عرض `free-trial-7d`: تجربة مجانية 7 أيام، للعملاء الجدد فقط.
3. **App integrity**:
   - اربط مشروع Google Cloud بـ Play Integrity.
   - فعّل **Automatic protection**: يحقن Google فحوص منع التعديل داخل التطبيق.
   - من صفحة **App signing** انسخ بصمة SHA-256 لمفتاح Google، وضعها في `PLAY_SIGNING_SHA256` عند البناء.
4. **Monetization setup ← Real-time developer notifications**: ضع اسم الموضوع (الخطوة 4).

### 4. Pub/Sub (في Google Cloud)
1. أنشئ موضوعًا، مثل `play-rtdn`.
2. امنح `google-play-developer-notifications@system.gserviceaccount.com` دور **Pub/Sub Publisher** على هذا الموضوع.
3. أنشئ اشتراك **Push** إلى:
   `https://nuwbcgpsyrdqaqzablis.supabase.co/functions/v1/play-rtdn?secret=<RTDN_SECRET>`

### 5. نشر الدوال
```bash
supabase functions deploy license --no-verify-jwt
```
```bash
supabase functions deploy play-rtdn --no-verify-jwt
```
```bash
supabase functions deploy delete-account --no-verify-jwt
```
```bash
supabase functions deploy revenuecat-webhook --no-verify-jwt
```

### RevenueCat
- مع `REVENUECAT_SECRET_KEY`: RevenueCat هو مصدر حالة الاشتراك؛ `license` تفحص Play Integrity ثم تسأل RevenueCat
  (`GET /v1/subscribers/{uid}`) وتصدر القسيمة. صف المستخدم في `subscriptions` مفتاحه `rc:<uid>`.
- **إشعارات Google Play (RTDN) تذهب إلى موضوع RevenueCat** لا إلى `play-rtdn` (Google يقبل موضوعًا واحدًا). `play-rtdn` يبقى للعمل دون RevenueCat فقط.
- `revenuecat-webhook` يحدّث صف `rc:<uid>` عند كل حدث.
- `delete-account` يلغي التجديد في Google Play برموز الشراء المحفوظة (RevenueCat لا يلغي اشتراكات Google)، ثم يحذف العميل من RevenueCat.
- في لوحة RevenueCat ← Project settings ← **Transfer behavior / Restore behavior**: اختر إبقاء الشراء مع الحساب الأصلي
  (لا نقله إلى حساب جديد)، حتى لا يُشارك اشتراك واحد بين حسابات.

### 6. بناء نسخة المتجر
متغيرات البيئة عند البناء:

| الاسم | من أين |
|---|---|
| `SUPABASE_ANON_KEY` | Supabase ← Project Settings ← API Keys (المفتاح العام anon أو publishable) |
| `HAMISH_KEYSTORE_B64` و `HAMISH_KEYSTORE_PASSWORD` و `HAMISH_KEY_ALIAS` و `HAMISH_KEY_PASSWORD` | ملف الأسرار |
| `PLAY_SIGNING_SHA256` | Play Console ← App signing |
| `GOOGLE_WEB_CLIENT_ID` | Client ID لعميل Web الجديد (الخطوة 0) |
| `CLOUD_PROJECT_NUMBER` | اختياري: الافتراضي في الكود هو المشروع الحالي 769777388576 |

بدون `GOOGLE_WEB_CLIENT_ID` و `CLOUD_PROJECT_NUMBER` يفشل بناء نسخة المتجر عمدًا، حتى لا تخرج نسخة مربوطة بالحساب القديم.

إذا وُجد مفتاح المتجر، يُحذف وضع Premium التجريبي من التطبيق تلقائيًا.

```bash
GITHUB_RUN_NUMBER=<الرقم> gradle bundleRelease
```

### 7. تسجيل الدخول بـ Google في نسخة المتجر
كل عميل Android في Google Cloud يقبل بصمة SHA-1 واحدة فقط. لذلك أنشئ عميلًا منفصلًا لكل بصمة، وكلها باسم الحزمة `com.hamishnotes.app`:
- عميل لمفتاح الرفع الجديد (`C8:03:A4:…`).
- عميل لمفتاح Google (من صفحة App signing).
- عميل لمفتاح التجربة (`2A:AD:09:…`) لنسخ التجربة التي تُثبَّت يدويًا. العميل القديم (`com.mynotes.app`) لم يعد مستخدمًا.

لا نمرّر nonce إلى `GetGoogleIdOption`، فلا يحتاج Supabase إليه. إن أُضيف لاحقًا: النسخة المشفّرة SHA-256 تذهب إلى Google، والنسخة الخام إلى Supabase.

## تحذيرات
- **اسم الحزمة:** نسخة المتجر `com.hamishnotes.app` (ونسخ التجربة بنفس الاسم). أول رفع يثبّته للأبد، وترتبط به Play Integrity و Automatic protection والمنتج `hamish_premium`.
- **البناء:** نسخة المتجر ملف `.aab` (لا APK). تُبنى محليًا (`gradle bundleRelease`) أو من GitHub Actions ← «Play Store bundle (AAB)» بعد وضع مفتاح الرفع في أسرار المستودع. ملف GitHub Actions (`build.yml`) يبني نسخ التجربة كما هو، وقيمتا Supabase العامتان لهما قيم افتراضية في `app/build.gradle.kts`.
- **الأجهزة بلا خدمات Google:** لا يعمل فيها Play Integrity ولا الشراء. المجاني يعمل فيها دون رسائل خطأ، والرسالة تظهر فقط إذا ضغط المستخدم زر الاشتراك.
