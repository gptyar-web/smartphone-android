# تلفن هوشمند — نسخه 1.0.0

برنامه اندرویدی شماره‌گیر با رابط کاربری مشکی/قرمز و آیکون فلزی انتخاب‌شده.

## رفتار برنامه
- وارد کردن 110 بلافاصله GPTYAR را باز می‌کند.
- وارد کردن 86 بلافاصله Call of Duty: Mobile را باز می‌کند.
- هیچ تماس تلفنی برقرار نمی‌شود و مجوز تماس درخواست نمی‌شود.
- برنامه فقط یک صفحه شماره‌گیر دارد.

## شناسه‌ها
- Application ID: com.telefonhooshmand.app
- GPTYAR: com.gptyar.application
- Call of Duty: Mobile: com.activision.callofduty.shooter
- Version: 1.0.0 (versionCode 1)
- Minimum Android: 6.0 (API 23)
- Compile SDK: 35
- Target SDK: 34

## ساخت خودکار APK
مخزن دارای GitHub Actions است. با هر Push به شاخه main، محیط Ubuntu، JDK 17، Android SDK Platform 35 و Build Tools نصب می‌شوند و APK با Gradle 8.9 ساخته می‌شود.

برای شروع ساخت دستی نیز از تب Actions، گردش کار Build Android APK را با گزینه Run workflow اجرا کنید.

پس از پایان موفق، فایل APK را از بخش Artifacts همان اجرای workflow دریافت کنید. نام Artifact:
TelefonHooshmand-v1.0.0-apk

نام فایل خروجی:
TelefonHooshmand-v1.0.0.apk

## آیکون
فایل آیکون انتخاب‌شده به‌صورت WebP فشرده در assets/app-icon.webp.b64 نگهداری می‌شود و گردش کار پیش از Build آن را به منبع mipmap اندروید تبدیل می‌کند.
