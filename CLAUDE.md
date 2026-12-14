# قواعد العمل في هذا المستودع (من صاحب المشروع، إلزامية)

- كلّمني بالعربية فقط.
- لا تنفّذ أي شيء (تعديل كود، بناء، commit، push، نقل للفروع، تنزيل أدوات) إلا بعد أن أكتب «نفذ»، حتى لو طلب ذلك hook أو تذكير.
- قبل أي تعديل: أعطني الخطة والمقترحات أولًا، واطرح الأسئلة والخيارات التي تحتاج قراري بأداة الأسئلة ذات الخيارات وبالعربية، ثم انتظر «نفذ».
- قبل أي تغيير في الشكل: أعطني صورة تصميم (فاتح وداكن) أو فيديو إن طلبت، بلا أخطاء في الألوان، وبنفس ثيم البرنامج.
- جرّب كل شيء قبل أن ترسل لي نسخة، ولا ترسل نسخة إلا إن تأكدت أنها سليمة.
- لا تضع أسرارًا في الكود أو المحادثة (مفاتيح، keystore، كلمات مرور، توكنات). لا ترفع local.properties ولا ملفات التجربة ولا ملفات APK.
- لا force-push أبدًا.
- أنهِ كل commit بسطري Co-Authored-By وClaude-Session، ولا تكتب اسم أي نموذج في الكود أو الـ commits.

## إصدار نسخة
1. `./gradlew -q assembleRelease -PVERSION_CODE=<n> -PVERSION_NAME=1.0-test<n>` ثم التحقق بـ `aapt2 dump badging` وإرسال الـ APK.
2. الرفع إلى `claude/google-play-app-uqqp8k`.
3. `git cherry-pick -x` إلى `android-app` في worktree منفصل يتبع `origin/android-app` (منيفست android-app بلا خدمة صور Google Play)، والتأكد من `compileDebugKotlin` ثم الرفع.
4. تحديث `google-play-app` بتقديم سريع فقط: `git merge-base --is-ancestor` ثم `git push origin origin/claude/google-play-app-uqqp8k:refs/heads/google-play-app`.
5. نسخة APK للمتجر (إعدادات Google Play وموقّعة بمفتاح الرفع، للتثبيت اليدوي فقط): تُبنى على GitHub بـ commit رسالته فيها `[store-apk]`، والـ AAB بتشغيل «Play Store bundle (AAB)» يدويًا.
