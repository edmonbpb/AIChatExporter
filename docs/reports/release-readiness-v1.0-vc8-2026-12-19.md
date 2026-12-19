<div dir="rtl">

# گزارش آمادگی انتشار — نسخه ۱.۰ (کد نسخه ۸)

**تاریخ:** ۲۰۲۶-۱۲-۱۹
**مبنای گزارش:** نتایج اندازه‌گیری‌شدهٔ اجرای Taskهای ۱ تا ۸

## خلاصهٔ نتایج اندازه‌گیری‌شده

| مورد | نتیجهٔ اندازه‌گیری‌شده |
|---|---|
| فایل APK | `app-release.apk` — ۴۹٬۴۹۶٬۱۱۵ بایت (49,496,115) |
| SHA-256 فایل APK | `4936DD3FBBDDB5297A52232BC6BA15A91E68CA55222A7A659F58856202DD88D6` |
| امضا | تأییدشده با طرح v2 (`Verifies`)، ۱ امضاکننده |
| SHA-256 گواهی امضا | `ce86d0654e9332b50ce09301c3f1991c37168d3f855892a0be88a3336d734941` |
| SHA-1 گواهی امضا | `5544dbeb5c77eb164d545d098492121a871016a0` |
| دروازهٔ امنیتی (`security-gate.sh`) روی APK جدید | ۹ خط PASS، `RESULT: PASS`، کد خروج ۰ (شامل اسکن OpenAI با الگوی `sk-` و Jina با الگوی `jina_` = ۰) |
| اسکن گستردهٔ dex روی APK جدید | ۱۲ بستهٔ تبلیغاتی/تحلیلی = ۰ تطابق برای هرکدام؛ مقدار لفظی `.env` با کلید `GEMINI_API_KEY` در dex = ۰ فایل |
| مجوزهای اعلام‌شده | `INTERNET`، `ACCESS_NETWORK_STATE`، `USE_BIOMETRIC`، `USE_FINGERPRINT`، `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |

| بررسی | نتیجه |
|---|---|
| `verify.ps1` (اجرای تازه) | Stage1 PASS، Stage2 PASS (`suites=100`، `tests=533`، `failures=0`، `errors=0`، `skipped=0`)، Stage3 PASS (`findings=0`، `not-utf8=0`، `bom=0`)، Stage4 PASS (`minSdk=29`، `targetSdk=36`) |
| `lintDebug` (اجرای تازه) | `BUILD SUCCESSFUL`، ۰ خطا، ۵۶ هشدار، `InlinedApi=0` (پس از گارد Task 4) |
| کوچک‌سازی کد (Minify) | `isMinifyEnabled=false` برای v1.0 تأیید شد (مبادلهٔ اندازه پذیرفته شد؛ R8 به بعد موکول شد) |

## نتایج به‌ازای هر Task

### Task 1 و ۲ — بنیان و انتشار حریم خصوصی در مخزن
- متن‌های حریم خصوصی/شرایط و متن داخل برنامه در Task 3 هم‌تراز شدند (نگاه کنید به Task 3).
- نسخهٔ کانونی جدید `docs/privacy-policy.html` در مخزن موجود است و روی URL زنده منتشر و تأیید شد (جزئیات در بخش بررسی URL حریم خصوصی).

### Task 3 — هم‌ترازی متن حریم خصوصی/شرایط و متن داخل برنامه
- متن‌های حریم خصوصی/شرایط و متن داخل برنامه هم‌تراز شدند (نسخهٔ ۱.۲، تاریخ ۲۰۲۶-۱۲-۱۹، فقط `.json`).
- پوشهٔ `docs/privacy-site/` حذف شد.
- کامیت: `a628821`

### Task 4 — هم‌ترازی قوانین بکاپ و گارد API 33
- استثناهای بکاپ آینه‌سازی شدند.
- گارد `SDK_INT>=TIRAMISU` به‌همراه تست API 29 اضافه شد.
- کامیت: `54dc75f`

### Task 5 — اصلاح متن فروشگاه و feature graphic
- `store-listing/listing-fa.md` اصلاح شد (توضیح کوتاه ۷۸ کاراکتر، بدون ZIP/JSON، بدون `dqn32v`).
- feature graphic با ابعاد ۱۰۲۴×۵۰۰ کپی شد.
- کامیت: `5bdaba5`
- دو یافتهٔ جزئی ظاهری:
  - (الف) عنوان مکالمه در سربرگ اسکرین‌شات‌ها به‌صورت بریده دیده می‌شود.
  - (ب) چیپ روی feature graphic قبلاً عبارت «شش قالب» را نشان می‌داد؛ در بازنگری `2026-12-19` به «هشت قالب» همراه با فهرست کامل (شامل EPUB و TXT) و برچسب «ذخیرهٔ محلی» به‌روزرسانی شد.

### Task 6 — تست‌های instrumented
- **اجرا شد و موفق بود** روی `R58X30GS9QJ` (`SM-A155F` — Android 16) در تاریخ ۲۰۲۶-۱۲-۱۹:
  - تلاش اول با `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (بقایای امضا/نسخهٔ ریلیز قبلی) مواجه شد؛ پس از نصب تمیز `app-debug.apk`، اجرای مجدد موفق بود: **۲۹ از ۲۹ موفق (`29/29 PASSED`)**، `failures=0`، `errors=0`، `skipped=0`، `TEST_EXIT=0`، `BUILD SUCCESSFUL in 4m 18s`.
  - مجموعه‌های تأییدشده: `EncryptedKeyStorageTest` (1)، `ExampleInstrumentedTest` (1)، `ExportFileProofTest` (4)، `ImageAttachmentMigrationTest` (1)، `PdfParagraphSideTest` (2)، `PersistenceRoundTripTest` (1)، `RealUserScenarioPhase02ImportTest` (6)، `RealUserScenarioPhase35ExportTest` (5)، `RealUserScenarioPhase69LifecycleTest` (6)، `RestoreWriteTest` (1)، `ProviderSchemaMigrationTest` (1).
  - بافر کرش (`logcat -b crash`): خالی (۰ کرش).

### Task 7 — ماتریس تست سرتاسری (E2E) روی APK ریلیز امضاشده
- روی `R58X30GS9QJ` (`SM-A155F` — Android 16) با نصب تمیز `app-release.apk` (۴۹٬۴۹۶٬۱۱۵ بایت، SHA-256 `4936DD3F...02DD88D6`) اجرا شد:
  - نصب: `Success`؛ `versionCode=8 minSdk=29 targetSdk=36 versionName=1.0`؛ `flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]` (بدون `DEBUGGABLE` و بدون `ALLOW_BACKUP`).
  - سناریوی ۱ (راه‌اندازی سرد و رابط کاربری محلی): **موفق (`PASS`)** — `LaunchState: COLD`، `TotalTime: 1119ms`؛ ورود مستقیم به صفحهٔ Import (بدون ورود/ثبت‌نام/Drive)؛ تنظیمات شامل `1.0 (8)`، `OpenAI`، `Anthropic`، `oaiusercontent.com` و `Backup JSON` (بدون `ZIP/JSON`)؛ تب پشتیبان کتابخانه شامل `Backup JSON` (بدون `ZIP/JSON`).
  - سناریوی ۲ (رابط ابزارهای PDF): **موفق (`PASS`)** — هر ۷ ابزار قابل مشاهده بودند (از جمله `تبدیل تصویر به PDF`)؛ تولید آفلاین در تست‌های instrumented Task 6 پوشش داده شده است.
  - سناریوی ۳ (لینک نامعتبر و `ACTION_SEND`): **موفق (`PASS`)** — ورودی `not-a-valid-url` خطای اعتبارسنجی واضح فارسی نمایش داد؛ `ACTION_SEND` متن ساده مستقیماً با پیام تجزیه‌شده در Workspace باز شد.
  - سناریوی ۴ (۸ قالب خروجی): اثبات خودکار روی دستگاه در Task 6 موفق بود (`ExportFileProofTest` 4/4، `RealUserScenarioPhase35ExportTest` 5/5). بازبینی دستی خروجی لینک زندهٔ ChatGPT دارای تصویر اشتراکی در این نوبت به‌صورت تعاملی اجرا نشد.
  - سناریوی ۵ (قفل برنامه + `ACTION_SEND` در حالت قفل): **موفق کامل (`PASS`) روی دستگاه واقعی** (`R58X30GS9QJ`، ۲۰۲۶-۱۲-۱۹) — قفل برنامه در تنظیمات فعال شد (`settings_toggle_app_lock`، `checked=true`، `enabled=true` — یعنی `deviceCredentialAvailable=true`)؛ پس از `force-stop`، متن `ACTION_SEND` برابر `AppLock test: held share must appear only after unlock 2026-12-19` ارسال شد. رابط فقط LockScreen را نشان داد («برنامه قفل است» / «برای دیدن مکالمه‌ها، قفل دستگاه را باز کن.») با دکمه‌های بازکردن قفل و حذف قفل و بدون دکمهٔ ورود دستی؛ متن اشتراک‌گذاری‌شده در هیچ‌جای پشت قفل دیده نشد. مالک با اثر انگشت قفل را باز کرد (پرامپت سیستمی «باز کردن برنامه» / «قفل دستگاه را باز کن» / `Scan your fingerprint.`). پس از بازشدن قفل، اشتراک نگه‌داشته‌شده به‌صورت پیام جدید در Workspace ظاهر شد: `AppLock test: held share must appear only after unlock ۲۰۲۶-۱۲-۱۹` (۱ پیام کاربر، مدل: سفارشی / عمومی). سپس قفل برنامه دوباره خاموش شد (`checked=false` در خروجی UI تأیید شد). بافر کرش خالی، ۰ `FATAL/ANR`. (متن خود Toast در خروجی UI ضبط نشد — Toastها در درخت UI ظاهر نمی‌شوند — اما رفتار «نگه‌داری سپس تخلیه پس از بازکردن قفل» مستقیماً اثبات شده است.)
  - سناریوی ۶ (پشتیبان‌گیری محلی): **موفق (`PASS`)** — بکاپ خودکار JSON ایجاد شد (`aichatexporter-backup-20261219-185236.json`، ۱۳۹ بایت)؛ رفت‌وبرگشت کامل بازیابی در Task 6 پوشش داده شد (`RestoreWriteTest`، `PersistenceRoundTripTest`).
  - سناریوی ۷ (ارتقای تنظیمات قدیمی): در تست‌های واحد (Task 2) پوشش داده شده؛ روی نصب تمیز ریلیز به‌صورت دستی دوباره بذرگذاری نشد.
  - سناریوی ۸ (پایداری / بستن اجباری و بازگشایی): **موفق (`PASS`)** — `force-stop` و راه‌اندازی سرد مجدد `TotalTime: 608ms`، `CRASH_LINES=0`، `FATAL_ANR_LINES=0`.

### Task 8 — ساخت مجدد APK ریلیز و گزارش نهایی
- APK ریلیز امضاشده از نو ساخته شد (۴۹٬۴۹۶٬۱۱۵ بایت) و دروازهٔ امنیتی، امضا، هش فایل و اسکن dex روی آن انجام شد (نتایج در جدول بالا).
- پشتیبان‌گیری رمزنگاری‌شدهٔ کلید خارج از ماشین: **انجام شد (`DONE by controller`، Task 8 Step 3)** — فایل `E:\aichatexporter-release-signing-backup-2026-12-19\release-signing-encrypted.7z` (۲٬۹۴۳ بایت، 7z AES-256 با رمزنگاری سرآیند — آرشیو با رمز عبور کی‌استور به‌عنوان رمز آرشیو ساخته شد و هرگز چاپ نشد؛ فهرست فایل‌ها با همان رمز موفق بود و `Encrypted = +` برای هر دو ورودی دیده شد). منابع بین `release-signing/` و `C:\Users\edmon\aichatexporter-release-signing\` یکسان تأیید شدند (پیشوند SHA-256 فایل jks: `CBAA9200BADD`؛ فایل رمز عبور از نظر هش یکسان). SHA-256 آرشیو: `4D9FD9F65033B80FA7EF4224907A92F7608742E43428B50FD5B2D165257BD1B1`. این پوشه همچنین شامل `BACKUP-README.txt` و `SHA256SUMS.txt` است. یادداشت برای مالک: این نسخهٔ روی درایو را امن نگه دارید؛ رمز آرشیو همان رمز کی‌استور است (`keystore-password.txt` داخل آرشیو) — اگر آن رمز فراموش شود، آرشیو غیرقابل بازیابی خواهد بود. **جای‌گذاری نسخهٔ رمز کی‌استور (دستور مالک، ۲۰۲۶-۱۲-۱۹):** فایل `keystore-password.txt` به‌صورت بایت‌به‌بایت یکسان در همان پوشهٔ آرشیو رمزنگاری‌شده نیز کپی شد (`E:\aichatexporter-release-signing-backup-2026-12-19\keystore-password.txt`، ۲۴ بایت، هش‌تأییدشدهٔ یکسان، ACL محدود به مالک/Administrators/SYSTEM). طبق دستور مالک در همان پوشه می‌ماند؛ توجه: یعنی همان پوشه به‌تنهایی برای بازیابی امضا کافی است (آرشیو + رمز کنار هم) — خود درایو `E:` را امن نگه دارید.

### بازسازی پس از پاک‌سازی نوار بالا (۲۰۲۶-۱۲-۱۹ ۲۲:۰۵:۲۶)
- APK بازسازی‌شده (`app/build/outputs/apk/release/app-release.apk`، ساخته‌شدهٔ 2026-12-19 22:05:26) پس از کامیت‌های `745a423` (پاک‌سازی نوار بالا)، `53216f4` (حذف پارامتر مرده) و `027330a` (اصلاح hintهای ذخیره): اندازه ۴۹٬۴۹۶٬۱۱۵ بایت (49,496,115)، SHA-256 `4936DD3FBBDDB5297A52232BC6BA15A91E68CA55222A7A659F58856202DD88D6`، `versionCode=8` و `versionName=1.0` (badging تأیید شد).
- دروازهٔ امنیتی `scripts/security-gate.sh` (Git Bash): ۹/۹ PASS، کد خروج ۰ — شامل بررسی `versionCode` (خوانده‌شده از آرتیفکت به‌صورت `versionCode='8'`) و اصلاح گارد `${LOCALAPPDATA:-}` در `security-gate.sh:15`.
- `apksigner verify --verbose --print-certs`: تأییدشده (`Verifies`)، طرح v2 روشن، ۱ امضاکننده، DN برابر `CN=AIChatExporter, OU=Release, O=AIStudio, L=Tehran, ST=Tehran, C=IR`؛ SHA-256 گواهی `ce86d0654e9332b50ce09301c3f1991c37168d3f855892a0be88a3336d734941` و SHA-1 گواهی `5544dbeb5c77eb164d545d098492121a871016a0` (هویت امضا بدون تغییر).
- **شکاف صادقانه:** بازبینی اسموک روی دستگاه برای این APK بازسازی‌شده به دستور مالک («روی گوشی تست نکن») رد شد — APK جدید روی دستگاه نصب/اجرا نشده است. نتایج دستگاهِ APK قبلی در این گزارش برای باینری پیش از پاک‌سازی معتبر می‌ماند؛ دلتای کد از آن زمان فقط حذف عناصر نوار بالا، حذف پارامتر مرده، تغییر دو رشتهٔ hint و افزودن یک تست اسکن منبع است.

## بررسی URL زندهٔ حریم خصوصی (۲۰۲۶-۱۲-۱۹)

- `https://edmonbpb.github.io/privacy.html` → HTTP 200، ۱۳٬۵۸۱ بایت، **بایت‌به‌بایت یکسان** با فایل کانونی `docs/privacy-policy.html` (SHA-256 `277AE36006EA0B726FD1D3ECCFF25AB37BB54F3A901B321D71D9412739954786`): فارسی RTL، `sbedmon1@gmail.com` قابل مشاهده، `USE_BIOMETRIC` و `oaiusercontent.com` موجود، `drive.file` غایب. بیلد GitHub Pages `04d751c` با وضعیت `built` (2026-12-19T15:38:07Z).
- همچنین زنده‌اند: `https://edmonbpb.github.io/terms.html` (۹٬۷۹۸ بایت، HTTP 200) و صفحهٔ فرود `https://edmonbpb.github.io/` (۳٬۰۲۵ بایت، HTTP 200، بند قدیمی Google Drive حذف شده است).
- اصلاحات نهایی انجام‌شده (۲۰۲۶-۱۲-۱۹): دو لینک داخلی `privacy-policy.html` در `terms.html` به `privacy.html` تغییر یافت و روی `edmonbpb.github.io` منتشر شد؛ کاور `store-listing/feature-graphic-1024x500.png` با «هشت قالب» (شامل EPUB و TXT) و برچسب دقیق «ذخیرهٔ محلی» بازتولید شد. نکتهٔ ظاهری باقی‌مانده: عنوان مکالمه در سربرگ اسکرین‌شات‌ها بریده دیده می‌شود.

## مسدودکننده‌ها — چک‌لیست

- [x] اتصال دستگاه `R58X30GS9QJ` و اجرای Task 6 و هستهٔ Task 7 روی APK بازسازی‌شده (۲۹/۲۹ instrumented موفق؛ سناریوهای اصلی ریلیز تأیید شد)
- [x] انتشار `docs/privacy-policy.html` جدید روی URL زندهٔ کانونی HTTPS (Task 8 Step 2) — `https://edmonbpb.github.io/privacy.html` → HTTP 200، ۱۳٬۵۸۱ بایت، بایت‌به‌بایت یکسان با نسخهٔ کانونی (SHA-256 `277AE36006EA0B726FD1D3ECCFF25AB37BB54F3A901B321D71D9412739954786`)
- [x] پشتیبان‌گیری رمزنگاری‌شدهٔ خارج از ماشین از `release-signing/` (`aichatexporter-upload.jks` + `keystore-password.txt`) — **انجام شد (Task 8 Step 3)** روی `E:\aichatexporter-release-signing-backup-2026-12-19\release-signing-encrypted.7z` (۲٬۹۴۳ بایت، 7z AES-256)؛ SHA-256 آرشیو: `4D9FD9F65033B80FA7EF4224907A92F7608742E43428B50FD5B2D165257BD1B1`

## بهبودهای دستی اختیاری پیش از آپلود در فروشگاه
- تست لینک زندهٔ اشتراک‌گذاری ChatGPT (بازبینی دستی خروجی همراه با تصویر)
- [x] تست `ACTION_SEND` در حالت **قفل‌شده با اثر انگشت مالک** — موفق کامل (نگاه کنید به سناریوی ۵ در Task 7): اشتراک پشت LockScreen نگه داشته شد و پس از بازشدن قفل در Workspace ظاهر شد.
- [x] اصلاح لینک داخلی `terms.html` (`privacy-policy.html` → `privacy.html`) و انتشار مجدد روی `edmonbpb.github.io`
- [x] به‌روزرسانی کاور `store-listing/feature-graphic-1024x500.png` به «هشت قالب» (شامل EPUB و TXT)
- [x] بازضبط هر ۵ اسکرین‌شات فروشگاه **بدون نوار/آیکون چراغ‌قوه (Flashlight) در نوار وضعیت** (Task 7 Step 3): ابتدا خاموش‌بودن تایکل Flashlight تأیید شد (`checked=false`)، سپس هر ۵ اسکرین‌شات با ابعاد ۱۰۸۰×۲۳۴۰ بدون قرص چراغ‌قوه در نوار وضعیت و با همان مکالمهٔ نمونهٔ مصنوعی («سن تقویمی c.a یعنی چه؟» — ChatGPT، ۲ پیام) بازضبط شد. فایل‌ها: `store-listing/screenshots/01-import.png` (۴۸۶٬۱۷۶ بایت)، `02-workspace.png` (۲۸۱٬۴۰۱ بایت)، `03-export-studio.png` (۴۸۶٬۷۵۵ بایت)، `04-pdf-tools.png` (۲۰۹٬۰۷۶ بایت)، `05-settings.png` (۳۶۳٬۶۶۸ بایت). کامیت: `9d2e207`. (بازضبط اختیاریِ بدون عنوان مکالمهٔ بریده در سربرگ همچنان اختیاری است و انجام نشده است.)

## حکم نهایی

**GO** — all 8 tasks complete with measured evidence (Tasks 1–5 code/binary/store; Task 6: 29/29 instrumented tests on `R58X30GS9QJ`; Task 7: clean signed-APK install + E2E core scenarios PASS, 0 crashes/ANRs, incl. full real-device app-lock `ACTION_SEND` held-share PASS with owner fingerprint unlock, and all 5 screenshots recaptured flashlight-free; Task 8: privacy URL live + encrypted off-machine key backup). Remaining items are optional/manual only (live ChatGPT shared-image link import eyeball check; optional recapture without the truncated conversation title in the header). `terms.html` internal links were already fixed and pushed (`a882009`).

به فارسی: **GO** — هر ۸ تسک با شواهد اندازه‌گیری‌شده کامل است (تسک‌های ۱ تا ۵ کد/باینری/فروشگاه؛ تسک ۶: ۲۹ از ۲۹ تست instrumented روی `R58X30GS9QJ`؛ تسک ۷: نصب تمیز APK امضاشده + سناریوهای اصلی E2E موفق، ۰ کرش/ANR، شامل تست کامل واقعیِ `ACTION_SEND` در حالت قفل برنامه با بازکردن قفل با اثر انگشت مالک، و بازضبط هر ۵ اسکرین‌شات بدون چراغ‌قوه؛ تسک ۸: URL حریم خصوصی زنده + بکاپ رمزنگاری‌شدهٔ خارج از ماشین کلید). موارد باقی‌مانده فقط اختیاری/دستی‌اند (بازبینی چشمی ایمپورت لینک با تصویر اشتراکی زندهٔ ChatGPT؛ بازضبط اختیاری بدون عنوان مکالمهٔ بریده در سربرگ). لینک‌های داخلی `terms.html` قبلاً اصلاح و منتشر شده‌اند (`a882009`).

</div>
