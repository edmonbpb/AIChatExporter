<div dir="rtl">

# گزارش آمادگی انتشار — نسخه ۱.۰ (کد نسخه ۸)

**تاریخ:** ۲۰۲۶-۱۲-۱۹
**مبنای گزارش:** نتایج اندازه‌گیری‌شدهٔ اجرای Taskهای ۱ تا ۸

## خلاصهٔ نتایج اندازه‌گیری‌شده

| مورد | نتیجهٔ اندازه‌گیری‌شده |
|---|---|
| فایل APK | `app-release.apk` — ۴۹٬۵۱۲٬۴۹۹ بایت |
| SHA-256 فایل APK | `555A0085513FA1B932ABD6187837568314FF55E18A73331809949A156F2AD51B` |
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
- نسخهٔ کانونی جدید `docs/privacy-policy.html` در مخزن موجود است، اما هنوز روی URL زنده منتشر نشده است (جزئیات در بخش بررسی URL حریم خصوصی).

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
  - (الف) نام نمایشی ناقص حساب در سربرگ اسکرین‌شات‌ها به‌صورت بریده دیده می‌شود.
  - (ب) چیپ روی feature graphic عبارت «شش قالب» (۶ قالب) را نشان می‌دهد، درحالی‌که v1.0 هشت قالب دارد — ناقص است، نه نادرست.

### Task 6 — تست‌های instrumented
- **اجرا نشد** — `adb devices -l` در ۲۰۲۶-۱۲-۱۹ خالی بود (دستگاه `R58X30GS9QJ` متصل نبود).

### Task 7 — ماتریس تست سرتاسری (E2E)
- **اجرا نشد** — به همان دلیل نبود دستگاه.
- شواهد جلسهٔ قبلی (۲۰۲۶-۱۲-۱۸) شامل نصب تمیز نسخهٔ ریلیز، استخراج ChatGPT و خروجی HTML بود، اما آن شواهد پیش از تغییرات Taskهای ۳ و ۴ است و باید روی APK بازسازی‌شده دوباره اجرا شود.

### Task 8 — ساخت مجدد APK ریلیز و گزارش نهایی
- APK ریلیز امضاشده از نو ساخته شد (۴۹٬۵۱۲٬۴۹۹ بایت) و دروازهٔ امنیتی، امضا، هش فایل و اسکن dex روی آن انجام شد (نتایج در جدول بالا).
- پشتیبان‌گیری کلید خارج از ماشین: تأیید مالک هنوز لازم است (Step 3 پاسخ داده نشده است).

## بررسی URL زندهٔ حریم خصوصی (۲۰۲۶-۱۲-۱۹)

- `https://edmonbpb.github.io/privacy.html` → HTTP 200، اما محتوای **قدیمی** است (بدون `USE_BIOMETRIC` و بدون `oaiusercontent`/`api.openai.com`، تاریخ قدیمی).
- `https://edmonbpb.github.io/AIChatExporter/privacy-policy.html` → 404.
- فایل کانونی جدید `docs/privacy-policy.html` (SHA-256 محلی: `277AE36006EA0B726FD1D3ECCFF25AB37BB54F3A901B321D71D9412739954786`) هنوز به‌صورت زنده منتشر نشده است.

## مسدودکننده‌ها — چک‌لیست

- [ ] اتصال دستگاه `R58X30GS9QJ` و اجرای Task 6 و Task 7 روی APK بازسازی‌شده
- [ ] انتشار `privacy-policy.html` جدید روی URL زندهٔ کانونی HTTPS و تأیید انطباق آن
- [ ] تأیید مالک برای پشتیبان‌گیری خارج از ماشین از `release-signing/`

## حکم نهایی

**CONDITIONAL NO-GO** — code/binary/store-assets are ready; publication is blocked ONLY by: (1) connect `R58X30GS9QJ` and run Task 6 + Task 7 on the rebuilt APK, (2) publish the new `privacy-policy.html` to the canonical live HTTPS URL and verify it matches, (3) owner confirms off-machine backup of `release-signing/`.

به فارسی: کد، باینری و دارایی‌های فروشگاه آماده‌اند؛ انتشار فقط به این سه مورد مسدود است: (۱) اتصال `R58X30GS9QJ` و اجرای Task 6 و Task 7 روی APK بازسازی‌شده، (۲) انتشار `privacy-policy.html` جدید روی URL زندهٔ کانونی HTTPS و تأیید انطباق آن، (۳) تأیید مالک برای پشتیبان‌گیری خارج از ماشین از `release-signing/`.

</div>
