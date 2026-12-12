# Special notebook — store listing and publishing checklist

> **Free launch (current release, `FREE_LAUNCH` = true):** every feature is free, there is no subscription screen, and the app does not contact RevenueCat or the subscription check. For this release:
> - Play Console: app is **Free**; In-app purchases: **No**; do not create subscription products yet.
> - Data safety: do **not** declare *Purchase history*; *Device or other IDs* only for ML Kit's installation ID.
> - Trader status: not selling anything yet, so you can declare yourself a non-trader for now (update it before adding the subscription).
> - The subscription can be turned on later **without an app update** (Supabase `app_config.subscriptions.enabled`). Before turning it on, restore the In-app purchases and Data safety answers below and update the description. Accounts created before the first switch-on keep Premium for free (early-user gift).

- App name on the store: **Special notebook** (same in Arabic; it must match the name the app shows, `app_name`). Max 30 characters.
- Developer account: **studio.hamish@gmail.com** · Developer name: **Hamish Studio** · Package: `com.hamishnotes.app`.
- Contact email on the listing, the privacy policy, the terms and in the app: **studio.hamish@gmail.com** (written with the dot everywhere; Gmail ignores dots, so it is the same account as studiohamish@gmail.com).
- Do not mention any other app or brand (title, description, keywords, screenshots). No "best", "#1", "free" or emoji in the title.

## Short description (max 80 characters)

- EN: Write, highlight and summarize your PDF lectures with your pen.
- AR: اكتب وميّز ولخّص محاضراتك بصيغة PDF بالقلم.

## Full description — English

Special notebook turns your PDF lectures into a study notebook.

- Write on any PDF with a fountain pen, ballpoint, brush pen or pencil, with pressure, line styles and stabilization.
- Highlight text that snaps to the words, and get an automatic summary of everything you highlighted.
- Shapes, arrows and connectors, sticky notes you can write or type on, text boxes and images.
- Lasso to move, resize, recolor or convert handwriting to typed text.
- Record a lecture while you write and tap your notes later to hear that moment.
- Flashcards, exam countdown, study timer and daily goal.
- Two documents side by side, page links, bookmarks and an editable outline.
- Works offline. Your files stay on your device.

## Full description — Arabic

«Special notebook» يحوّل محاضراتك بصيغة PDF إلى دفتر مذاكرة.

- اكتب على أي ملف PDF بقلم حبر أو جاف أو فرشاة أو رصاص، مع الضغط ونمط الخط وتثبيته.
- ميّز النص فيلتصق بالكلمات، واحصل على ملخص تلقائي لكل ما ميّزته.
- أشكال وأسهم وموصلات، وملاحظات لاصقة تكتب عليها بالقلم أو بلوحة المفاتيح، ومربعات نص وصور.
- حدّد كتابتك لتحريكها أو تكبيرها أو تغيير لونها أو تحويلها إلى نص مكتوب.
- سجّل المحاضرة أثناء الكتابة، ثم اختر كتابتك لتسمع ما قيل لحظتها.
- بطاقات مراجعة، وعدّاد للامتحان، ومؤقت مذاكرة وهدف يومي.
- مستندان جنبًا إلى جنب، وروابط بين الصفحات، وعلامات، وفهرس قابل للتعديل.
- يعمل دون إنترنت، وملفاتك تبقى على جهازك.

## Category and rating

- Category: Education (or Productivity).
- Content rating questionnaire: no violence, no user-generated content shared with others, no ads → expected rating: Everyone / 3+.
- Target audience: 13+ (students). Not designed for children.
- Ads: No. In-app purchases: **Yes**, Special notebook Premium yearly subscription with a 7-day free trial (Google Play Billing, product `hamish_premium`).

## Data safety form (matches the code as of December 2026; you are responsible for the final answers)

Privacy policy URL: https://omarabukarsh.github.io/hamishnotes-site/privacy/
Terms of use URL (optional, for the listing/website): https://omarabukarsh.github.io/hamishnotes-site/terms/
Account deletion URL: https://omarabukarsh.github.io/hamishnotes-site/delete/
(Source: `site/`, published from the public repo omarabukarsh/hamishnotes-site via GitHub Pages.)

**Does the app collect or share user data? Yes (collects). Shared with third parties: No** (Supabase, Google and RevenueCat act as service providers, which Play does not count as sharing).
**Encrypted in transit: Yes. Users can request deletion: Yes** (in the app, and via the deletion URL).

| Play category › type | Collected | Optional? | Purposes | Source in code |
|---|---|---|---|---|
| Personal info › Email address | Yes | Optional (needed only to subscribe) | App functionality, Account management | Google sign-in → Supabase Auth |
| Personal info › Name | Yes | Optional | App functionality, Account management | Google sign-in → Supabase Auth |
| Personal info › User IDs | Yes | Optional | App functionality, Account management | Google / Supabase user ID |
| Personal info › Other info | Yes | Optional | App functionality, Account management | Google profile picture link (stored by Supabase Auth from the sign-in token) |
| Financial info › Purchase history | Yes | Optional | App functionality, Account management, Fraud prevention | `subscriptions` table (purchase token, plan, status, expiry, trial); RevenueCat (purchase records) |
| Device or other IDs | Yes | Required for Premium; ML Kit collects automatically | App functionality, Fraud prevention/security; Analytics (ML Kit) | Hashed device ID in the grant and `integrity_failures`; ML Kit installation ID; RevenueCat install identifier (no advertising ID: AD_ID is removed from the manifest) |
| App info and performance › Diagnostics | Yes | Collected automatically | Analytics | Google ML Kit diagnostics |
| App info and performance › Other app performance data | Yes | Collected automatically | Fraud prevention/security | Play Integrity verdict stored only when a check fails |

Not collected (stays on the device only): files and docs, photos (picked with the Android photo picker, copies kept on the device in “Recently used”), audio recordings, handwriting, highlights, summaries, study stats, contacts, location, messages.
Android Auto Backup may copy app data into the user's own Google backup; that is not collection by the developer, and the privacy policy says so.
Payment card details: never received (Google Play Billing).
IP addresses appear only in short-lived hosting logs and the Supabase Auth security log, and are not used to infer location.
Font downloads go directly from the device to GitHub / jsDelivr (public Google Fonts files); the developer receives nothing.

ML Kit disclosure reference: https://developers.google.com/ml-kit/android-data-disclosure

## Permissions to explain in Play Console

- RECORD_AUDIO: lecture recording, saved only on the device (only asked when the user starts a recording).
- POST_NOTIFICATIONS / RECEIVE_BOOT_COMPLETED: optional daily study reminder (inexact alarm; no exact-alarm permission).
- Photos: **no permission** (no READ_MEDIA_IMAGES / READ_MEDIA_VIDEO / READ_EXTERNAL_STORAGE; the manifest removes them even if a library adds them). Images are picked with the Android photo picker (`PickVisualMedia`), so the Photo and video permissions declaration does not apply.
- Biometric: optional document lock.
- No location, contacts, SMS, call log, accessibility, foreground service or "all files access" permissions.
- Advertising ID: **No** (the app has no ads and no AD_ID permission). Answer "No" in App content → Advertising ID; if Play reports AD_ID in the merged manifest, add `<uses-permission android:name="com.google.android.gms.permission.AD_ID" tools:node="remove"/>`.

## Publishing steps

1. Create a Google Play developer account (one-time USD 25 fee) and verify your identity. Libya supports developer and merchant registration (default currency USD) — check the official list again before you start: https://support.google.com/googleplay/android-developer/answer/9306917
2. If you will sell the app or add in-app purchases: create a payments profile (merchant account). Payouts require a bank account that can receive international transfers in USD.
3. Copy the updated `site/` (privacy/, terms/, delete/) to the public repo omarabukarsh/hamishnotes-site so the live pages show **Special notebook**, **Hamish Studio** and **studio.hamish@gmail.com** — the pages must match the listing before you submit.
4. Create a new **upload key** (keystore) outside the repository, keep two backups, and enroll in **Play App Signing**. Do not commit it. (The current committed keystore is for test builds only.)
5. Build the **Android App Bundle (.aab)** — Play does not accept APKs for new apps — with GitHub Actions → "Play Store bundle (AAB)" (or `gradle bundleRelease` locally), upload it to Internal testing first, and upload `mapping.txt` with each release. Steps and version-code rules: `CHECKLIST.md` section 5.
6. Fill in: store listing (texts above), screenshots of your own app only, app icon 512×512, feature graphic 1024×500, content rating, target audience, data safety, privacy policy URL, ads = no.
7. New personal developer accounts must run a closed test with testers for a period before production access — follow the Play Console instructions.
8. App content in Play Console (all required before review): Privacy policy, App access (sign-in is optional: say "All functionality is available without special access", or give a test Google account if a reviewer needs Premium — use a license tester), Ads = No, Content rating, Target audience 13+, Data safety (table above), Government apps = No, Financial features = No, Health = No, Advertising ID = No.
9. Monetize → Subscriptions: product `hamish_premium` with the yearly base plan and the 7-day free trial offer, then add the reviewer/testers as **License testers** (Settings → License testing).
10. Trader status (EU Digital Services Act): selling a subscription makes you a trader. Play Console shows your name, address, phone and email (studio.hamish@gmail.com) to EU users, so prepare a business address and phone first.
11. Before going commercial: trademark search for "Special notebook" (and the developer name "Hamish Studio") (WIPO Global Brand Database + Libyan trademark office), and a lawyer review of name, listing, privacy policy and terms.
