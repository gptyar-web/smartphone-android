# تلفن هوشمند

برنامه اندرویدی شماره‌گیر مشکی/قرمز به همراه پنل مدیریت نسخه‌ها.

## برنامه اندروید

- نام برنامه: تلفن هوشمند
- شناسه بسته: `com.telefonhooshmand.app`
- نسخه سورس فعلی: `1.1.0` (کد نسخه 2)
- حداقل اندروید: 6.0 (API 23)
- وارد کردن 110: اجرای GPTYAR
- وارد کردن 86: اجرای Call of Duty: Mobile
- شماره‌گیر با کلیدهای دایره‌ای و بدون حروف انگلیسی
- دریافت اطلاعات سازنده و بررسی بروزرسانی از Supabase
- نصب بروزرسانی از طریق نصب‌کننده رسمی اندروید؛ تأیید کاربر و اجازه نصب از این منبع لازم است.

## پنل مدیریت GitHub Pages

پس از فعال‌سازی Pages در تنظیمات مخزن، پنل در این نشانی منتشر می‌شود:

https://gptyar-web.github.io/smartphone-android/

برای فعال‌سازی اولیه:
1. وارد Settings مخزن شوید.
2. از منوی Pages بخش Build and deployment را باز کنید.
3. در Source گزینه GitHub Actions را انتخاب کنید.
4. workflow با نام Deploy Admin Panel to GitHub Pages را اجرا کنید.

پنل شامل ورود مدیر، ثبت نام سازنده، بارگذاری APK، تعیین شماره نسخه، ثبت تغییرات و انتخاب بروزرسانی اختیاری/اجباری است.

## Supabase

پروژه فعلی مورد استفاده:
- Project ref: `efibfevyiepkwpnobaro`
- URL: `https://efibfevyiepkwpnobaro.supabase.co`
- جداول اختصاصی با پیشوند `th_`
- Storage bucket: `telefon-hooshmand-apks`
- Edge Function راه‌اندازی مدیر: `th-admin-bootstrap`

هیچ کلید محرمانه service-role یا رمز عبوری در این مخزن قرار نمی‌گیرد. کلید publishable داخل برنامه و پنل، کلید عمومی کم‌دسترسی است و دسترسی واقعی با RLS محدود می‌شود.

### راه‌اندازی مدیر اولیه

کد یک‌بارمصرف راه‌اندازی را فقط در پنل وارد کنید. تابع سمت سرور یک مدیر با نام کاربری `admin` و رمز تصادفی ایجاد می‌کند و رمز فقط یک‌بار برمی‌گردد. پس از استفاده، کد باطل می‌شود.

## ساخت APK

GitHub Actions با JDK 17، Android SDK 35 و Gradle 8.9 اجرا می‌شود.

- APK آزمایشی: `TelefonHooshmand-v1.1.0-debug.apk`
- APK انتشار با امضای ثابت (پس از ثبت GitHub Actions Secrets): `TelefonHooshmand-v1.1.0.apk`

### امضای ثابت برای بروزرسانی

برای اینکه نصب نسخه جدید روی نسخه قبلی بدون خطای امضا انجام شود، همه نسخه‌های انتشار باید با همان keystore امضا شوند. فایل keystore را به مخزن عمومی اضافه نکنید.

Secrets لازم در Settings → Secrets and variables → Actions:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

تا وقتی این Secrets ثبت نشده‌اند، workflow فقط APK آزمایشی debug تولید می‌کند. نسخه 1.0.0 قبلی با کلید موقت GitHub Actions امضا شده بود؛ برای نصب نخستین نسخه با کلید ثابت، ابتدا نسخه قبلی را حذف و سپس APK انتشار جدید را نصب کنید.

## پایگاه داده

تمام اشیای اختصاصی این اپلیکیشن با پیشوند `th_` نام‌گذاری شده‌اند و RLS فعال دارند. جداول آموزشی موجود تغییر داده نشده‌اند.
