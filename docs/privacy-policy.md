# سیاست حریم خصوصی AIChatExporter

آخرین به‌روزرسانی: ۱۹ دسامبر ۲۰۲۶ — نسخهٔ ۱.۲ (انتشار محلی v1.0، ابری غیرفعال)

این سند توضیح می‌دهد برنامهٔ اندرویدی **AIChatExporter** (شناسهٔ بستهٔ `com.aistudio.aichatexporter`) چه اطلاعاتی را ذخیره می‌کند، چه اطلاعاتی را از دستگاه بیرون می‌فرستد، و برای هر مورد چه کنترلی در اختیار شماست. این برنامه برای تبدیل گفتگوهای هوش مصنوعی به سند (Word، PowerPoint، PDF، HTML، Markdown، متن و JSON) ساخته شده است.

خلاصهٔ یک‌خطی: **گفتگوهای شما به‌طور پیش‌فرض روی همین گوشی می‌مانند؛ چیزی برای ما فرستاده نمی‌شود، حساب کاربری روی سرور ما وجود ندارد، و هر ارسالِ بیرونی فقط با کارِ خودِ شما و به مقصدی مشخص انجام می‌شود.**

## ۱. چه اطلاعاتی روی دستگاه شما ذخیره می‌شود

همهٔ موارد زیر در حافظهٔ خصوصی برنامه روی همین گوشی ذخیره می‌شوند و در اختیار ما نیستند:

- متن گفتگوهایی که وارد یا استخراج می‌کنید، همراه با عنوان، پلتفرم، نام مدل، برچسب‌ها، یادداشت‌ها و زمان‌ها.
- متن پالایش‌شده و تاریخچهٔ پالایش.
- فهرست فایل‌های صادرشده (نام، قالب، مسیر و حجم) تا در کتابخانه نمایش داده شوند.
- در این انتشار ورود با گوگل غیرفعال است؛ هیچ پروفایل حسابی ذخیره نمی‌شود.
- تنظیمات برنامه، از جمله کلید «موتور خواندن» اگر خودتان وارد کرده باشید.

فایل‌های صادرشده در پوشهٔ Download گوشی (از طریق MediaStore) و در حافظهٔ خصوصی برنامه ذخیره می‌شوند.

## ۲. چه زمانی اطلاعات از دستگاه بیرون می‌رود

هیچ داده‌ای به‌طور خودکار به ما فرستاده نمی‌شود. ارسال فقط در این موارد و فقط با اقدام شما رخ می‌دهد:

1. **استخراج از لینک اشتراک‌گذاری.** وقتی لینک یک گفتگو (مانند ChatGPT یا Claude) را وارد می‌کنید، برنامه همان صفحه را مستقیماً یا در WebView از خودِ آن سرویس می‌خواند. اگر سرویس دسترسی مستقیم را نداد، ممکن است درخواست از طریق واسط `api.allorigins.win` انجام شود. نشانی لینک برای همان درخواست به مقصد می‌رود.
2. **کلید «موتور خواندن» (r.jina.ai).** اگر خودتان این کلید را در تنظیمات وارد کنید، برنامه برای رندر صفحهٔ جاوااسکریپتی، همان لینک را به `r.jina.ai` می‌فرستد و کلید شما در سرآمدم (هدر) درخواست قرار می‌گیرد. این کلید اختیاری است و می‌توانید خالی بگذارید.
3. **تصویرهای اشتراکی ChatGPT (فقط خروجی HTML/EPUB).** برای نشانی‌های تصویری اشتراکی، برنامه نشانی واقعی تصویر را از `chatgpt.com/backend-anon/...` می‌گیرد و تصویر امضاشده را از `oaiusercontent.com` دانلود می‌کند.
4. **پالایش هوشمند آنلاین.** اگر پالایش را با مدل آنلاین انجام دهید، متن گفتگو با کلید API خودتان به سرویس پیکربندی‌شده — Google Gemini (`generativelanguage.googleapis.com`)، OpenAI (`api.openai.com`) یا Anthropic (`api.anthropic.com`) — فرستاده می‌شود تا خلاصه/ساختار ساخته شود. حالت پالایش آفلاین هیچ چیزی ارسال نمی‌کند.
5. **ورود با گوگل و پشتیبان‌گیری Google Drive.** در این انتشار (v1.0 محلی) هر دو غیرفعال‌اند و هیچ داده‌ای ارسال نمی‌کنند. پشتیبان‌ها فقط فایل‌های `.json` روی همین گوشی‌اند.

### ۲.۱ سرویس‌هایی که ممکن است داده ببینند

هر مورد بالا به یک سرویس بیرونی می‌رسد که سیاست حریم خصوصی خودش را دارد. ما هیچ‌کدام از این سرویس‌ها را نمی‌گردانیم و کنترلی روی داده‌ای که دریافت می‌کنند نداریم.

| سرویس | چه چیزی می‌بیند | چه زمانی | سیاست خودش |
|---|---|---|---|
| ChatGPT (OpenAI) | نشانی صفحهٔ اشتراک‌گذاری و درخواست خواندن آن | وقتی لینک ChatGPT را وارد می‌کنید | `openai.com/policies/privacy-policy` |
| Claude (Anthropic) | نشانی صفحهٔ اشتراک‌گذاری و درخواست خواندن آن | وقتی لینک Claude را وارد می‌کنید | `anthropic.com/legal/privacy` |
| Google (Gemini API) | متن گفتگویی که پالایش آنلاین می‌کنید | فقط وقتی پالایش آنلاین را خودتان اجرا کنید | `policies.google.com/privacy` |
| OpenAI (API) | متن گفتگویی که پالایش آنلاین می‌کنید | فقط وقتی OpenAI را پیکربندی کرده و پالایش آنلاین را خودتان اجرا کنید | `openai.com/policies/privacy-policy` |
| Anthropic (API) | متن گفتگویی که پالایش آنلاین می‌کنید | فقط وقتی Anthropic را پیکربندی کرده و پالایش آنلاین را خودتان اجرا کنید | `anthropic.com/legal/privacy` |
| r.jina.ai | نشانی لینک، همراه با کلیدی که خودتان وارد کرده‌اید | فقط اگر کلید موتور خواندن را پر کرده باشید | سیاست خودِ همان سرویس |
| api.allorigins.win | نشانی لینک، وقتی سرویس مبدا دسترسی مستقیم را ببندد | فقط در همان درخواست جایگزین | سیاست خودِ همان سرویس |

## ۳. چه کارهایی انجام نمی‌دهیم

- هیچ داده‌ای را نمی‌فروشیم و در اختیار شخص یا شرکت دیگری نمی‌گذاریم.
- هیچ ابزار تبلیغاتی، ردیابی رفتاری، تحلیل مصرف یا گزارش خرابیِ متصل به سرور در برنامه نیست.
- هیچ داده‌ای را برای آموزش مدل به کسی نمی‌دهیم.
- به مخاطبین، رسانه‌ها، موقعیت مکانی یا میکروفون دسترسی نمی‌خواهیم.

## ۴. اجازه‌هایی که برنامه می‌خواهد

- **اینترنت:** برای خواندن لینک اشتراک‌گذاری و پالایش آنلاین.
- **حالت شبکه (`ACCESS_NETWORK_STATE`):** برای بررسی وضعیت اتصال پیش از درخواست‌های شبکه.
- **زیست‌سنجی (`USE_BIOMETRIC`):** فقط برای قفل اختیاریِ خودِ دستگاه (اثر انگشت)، اگر آن را فعال کنید.

## ۵. نگهداری، حذف و کنترل شما

- داده‌ها تا زمانی که خودتان پاک نکنید روی گوشی می‌مانند. حذف یک گفتگو از کتابخانه یا پاک‌کردن داده‌های برنامه در تنظیمات اندروید، آن‌ها را برای همیشه از دستگاه پاک می‌کند.
- فایل‌های پشتیبان فقط روی همین گوشی‌اند (`filesDir/backups/*.json`)؛ برنامه هیچ نسخه‌ای نزد خود نگه نمی‌دارد و در این انتشار هیچ پشتیبانِ ابری ساخته نمی‌شود.
- کلید «موتور خواندن» فقط روی دستگاه ذخیره می‌شود و با خالی‌کردن همان فیلد پاک می‌شود.

## ۶. امنیت

- ارتباط با سرویس‌های بیرونی روی HTTPS انجام می‌شود.
- داده‌ها در حافظهٔ خصوصی برنامه و پایگاه‌دادهٔ محلی نگه‌داری می‌شوند؛ برنامه از قفل صفحه و رمزنگاری خودِ اندروید برای حفاظت دستگاه بهره می‌برد.
- هیچ رمز عبور حسابی در برنامه ذخیره نمی‌شود؛ کلیدهای API فقط روی دستگاه و در حافظهٔ خصوصی برنامه‌اند.

## ۷. کودکان

این برنامه برای استفادهٔ عمومی ساخته شده و آگاهانه اطلاعاتی از کودکان زیر ۱۳ سال جمع‌آوری نمی‌کند؛ چون هیچ اطلاعاتی برای ما جمع‌آوری نمی‌شود.

## ۸. تغییرات این سیاست

اگر رفتار برنامه در آینده تغییر کند، این سند پیش از انتشار آن نسخه به‌روزرسانی می‌شود و تاریخ و شمارهٔ نسخهٔ بالای صفحه تغییر می‌کند.

## ۹. استفادهٔ مجاز و مسئولیت شما

از برنامه فقط روی محتوایی استفاده کنید که حق دسترسی به آن را دارید. هرگونه استفادهٔ غیرمجاز، نقض شرایط سرویسِ سرویسِ مبدا، نقض حریم خصوصی دیگران یا فعالیت غیرقانونی، صرفاً بر عهدهٔ خودِ شماست و توسعه‌دهنده مسئولیتی در قبال آن نمی‌پذیرد.

## ۱۰. تماس

برای پرسش، درخواست حذف داده یا گزارش مشکل:

- رایانامه: sbedmon1@gmail.com
- مخزن پروژه: `github.com/edmonbpb/AIChatExporter`

---

# AIChatExporter Privacy Policy (English summary)

Last updated: 19 December 2026 — version 1.2 (local-only v1.0 release; cloud disabled)

AIChatExporter is an Android app that turns AI conversations into documents. **Your conversations stay on your phone by default.** There is no account on any server of ours and no analytics, advertising or crash reporting.

Data leaves the device only when you act:

- importing a shared link fetches that page directly from the source service (or through `api.allorigins.win` / `r.jina.ai` when the site blocks direct access);
- ChatGPT shared-image resolution + signed image download (`chatgpt.com/backend-anon/...`, `oaiusercontent.com`) — HTML/EPUB export only;
- online AI distillation sends the conversation text, using your own API key, to the configured provider — Google Gemini (`generativelanguage.googleapis.com`), OpenAI (`api.openai.com`), or Anthropic (`api.anthropic.com`); offline distillation sends nothing;
- Google Sign-In and Google Drive backup are DISABLED in this release and send no data. Backups are `.json` files on this device only.

Third-party services that may see data, and their own policies: OpenAI (`openai.com/policies/privacy-policy`), Anthropic (`anthropic.com/legal/privacy`), Google (`policies.google.com/privacy`), r.jina.ai and api.allorigins.win (their own policies apply). None of them is operated by us.

We never sell data, never share it with third parties, and never use it to train models. You can delete everything by deleting conversations in the app or clearing app data.

Use only on content you have the right to access. Any misuse — violating a service's Terms, privacy, or the law — is solely your responsibility.

Contact: sbedmon1@gmail.com
