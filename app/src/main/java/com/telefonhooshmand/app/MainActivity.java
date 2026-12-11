package com.telefonhooshmand.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(8, 9, 12);
    private static final int KEY_TOP = Color.rgb(35, 37, 44);
    private static final int KEY_BOTTOM = Color.rgb(17, 19, 25);
    private static final int RED = Color.rgb(255, 38, 53);
    private static final int MUTED = Color.rgb(137, 143, 154);
    private static final String SUPABASE_URL = "https://efibfevyiepkwpnobaro.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW";
    private static final String APK_BUCKET = "telefon-hooshmand-apks";

    private final StringBuilder enteredNumber = new StringBuilder();
    private TextView numberDisplay;
    private TextView hintDisplay;
    private TextView creatorDisplay;
    private String creatorName = "";
    private File pendingUpdateFile;
    private boolean updateDialogShown = false;
    private boolean infoScreenVisible = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        window.getDecorView().setSystemUiVisibility(0);
        showDialer();
        loadCreatorName();
        checkForUpdates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingUpdateFile != null && pendingUpdateFile.exists() && canInstallPackages()) {
            File file = pendingUpdateFile;
            pendingUpdateFile = null;
            installApk(file);
        }
    }

    private void showDialer() {
        infoScreenVisible = false;
        setContentView(createDialerScreen());
        refreshNumber();
    }

    private View createDialerScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(18), dp(12), dp(18), dp(15));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView menu = new TextView(this);
        menu.setText("☰");
        menu.setTextColor(Color.WHITE);
        menu.setTextSize(25);
        menu.setGravity(Gravity.CENTER);
        menu.setBackground(roundBackground(Color.rgb(25, 27, 34), Color.rgb(60, 38, 44), dp(15)));
        menu.setOnClickListener(v -> showInfoScreen());
        header.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(46)));

        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("تلفن هوشمند");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.RIGHT);
        titleBox.addView(title);

        TextView version = new TextView(this);
        version.setText("نسخه " + BuildConfig.VERSION_NAME);
        version.setTextColor(MUTED);
        version.setTextSize(10);
        version.setGravity(Gravity.RIGHT);
        titleBox.addView(version);
        header.addView(titleBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
        root.addView(header);

        View accent = new View(this);
        GradientDrawable accentBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.TRANSPARENT, RED, Color.TRANSPARENT});
        accentBg.setCornerRadius(dp(2));
        accent.setBackground(accentBg);
        LinearLayout.LayoutParams accentParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2));
        accentParams.topMargin = dp(7);
        accentParams.bottomMargin = dp(5);
        root.addView(accent, accentParams);

        LinearLayout displayArea = new LinearLayout(this);
        displayArea.setGravity(Gravity.CENTER);
        displayArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams displayParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(90));
        displayParams.bottomMargin = dp(5);
        root.addView(displayArea, displayParams);

        numberDisplay = new TextView(this);
        numberDisplay.setTextColor(Color.WHITE);
        numberDisplay.setTextSize(38);
        numberDisplay.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        numberDisplay.setGravity(Gravity.CENTER);
        numberDisplay.setTextDirection(View.TEXT_DIRECTION_LTR);
        numberDisplay.setSingleLine(true);
        numberDisplay.setHorizontallyScrolling(true);
        numberDisplay.setPadding(dp(4), 0, dp(4), 0);
        displayArea.addView(numberDisplay, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(55)));

        hintDisplay = new TextView(this);
        hintDisplay.setText("شماره را وارد کنید");
        hintDisplay.setTextColor(MUTED);
        hintDisplay.setTextSize(11);
        hintDisplay.setGravity(Gravity.CENTER);
        displayArea.addView(hintDisplay, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(22)));

        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(keypad, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        String[][] keys = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"*", "0", "⌫"}
        };

        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r < keys.length - 1) rowParams.bottomMargin = dp(5);
            keypad.addView(row, rowParams);

            for (int c = 0; c < keys[r].length; c++) {
                final String key = keys[r][c];
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                cellParams.leftMargin = dp(4);
                cellParams.rightMargin = dp(4);
                row.addView(cell, cellParams);

                TextView button = createKey(key);
                FrameLayout.LayoutParams circleParams = new FrameLayout.LayoutParams(
                        dp(70), dp(70), Gravity.CENTER);
                cell.addView(button, circleParams);
                button.setOnClickListener(v -> onKeyPressed(key));
            }
        }
        return root;
    }

    private TextView createKey(String digit) {
        TextView key = new TextView(this);
        key.setGravity(Gravity.CENTER);
        key.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        key.setTextColor(digit.equals("⌫") ? RED : Color.WHITE);
        key.setTextSize(digit.equals("⌫") ? 25 : 28);
        key.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        key.setIncludeFontPadding(false);
        key.setElevation(dp(4));
        key.setBackground(circleBackground(digit.equals("⌫")));
        key.setText(digit);
        key.setContentDescription(digit.equals("⌫") ? "حذف آخر نویسه" : "عدد " + digit);
        key.setFocusable(true);
        return key;
    }

    private GradientDrawable circleBackground(boolean delete) {
        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{KEY_TOP, KEY_BOTTOM});
        shape.setShape(GradientDrawable.OVAL);
        shape.setStroke(dp(1), delete ? Color.rgb(145, 30, 43) : Color.rgb(62, 39, 45));
        return shape;
    }

    private GradientDrawable roundBackground(int color, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        shape.setStroke(dp(1), stroke);
        return shape;
    }

    private void onKeyPressed(String key) {
        if (key.equals("⌫")) {
            if (enteredNumber.length() > 0) {
                enteredNumber.deleteCharAt(enteredNumber.length() - 1);
                refreshNumber();
            }
            return;
        }

        if (!key.matches("[0-9*#]")) return;
        enteredNumber.append(key);
        refreshNumber();

        String value = enteredNumber.toString();
        if (value.equals("110")) {
            launchTarget(true);
        } else if (value.equals("86")) {
            launchTarget(false);
        }
    }

    private void refreshNumber() {
        if (numberDisplay == null || hintDisplay == null) return;
        numberDisplay.setText(enteredNumber.toString());
        int length = enteredNumber.length();
        float size = Math.max(18f, 38f - Math.max(0, length - 12) * 1.2f);
        numberDisplay.setTextSize(size);
        hintDisplay.setVisibility(length == 0 ? View.VISIBLE : View.INVISIBLE);
    }

    private void launchTarget(boolean gptyar) {
        String packageName = gptyar
                ? "com.gptyar.application"
                : "com.activision.callofduty.shooter";

        PackageManager pm = getPackageManager();
        Intent launchIntent = pm.getLaunchIntentForPackage(packageName);

        if (launchIntent == null && !gptyar) {
            launchIntent = pm.getLaunchIntentForPackage("com.garena.game.codm");
        }

        if (launchIntent == null) {
            String appName = gptyar ? "GPTYAR" : "Call of Duty: Mobile";
            Toast.makeText(this, appName + " نصب نیست یا پیدا نشد.", Toast.LENGTH_LONG).show();
            enteredNumber.setLength(0);
            refreshNumber();
            return;
        }

        enteredNumber.setLength(0);
        refreshNumber();
        try {
            startActivity(launchIntent);
        } catch (Exception e) {
            Toast.makeText(this, "باز کردن برنامه ناموفق بود.", Toast.LENGTH_LONG).show();
        }
    }

    private void showInfoScreen() {
        infoScreenVisible = true;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(22), dp(18), dp(22), dp(18));

        TextView back = new TextView(this);
        back.setText("بازگشت  ←");
        back.setTextColor(Color.WHITE);
        back.setTextSize(16);
        back.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        back.setPadding(0, 0, 0, dp(16));
        back.setOnClickListener(v -> showDialer());
        root.addView(back, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        View accent = new View(this);
        accent.setBackground(roundBackground(RED, RED, dp(2)));
        root.addView(accent, new LinearLayout.LayoutParams(dp(54), dp(3)));

        TextView heading = new TextView(this);
        heading.setText("درباره برنامه");
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(23);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(66));
        headingParams.topMargin = dp(20);
        root.addView(heading, headingParams);

        TextView label = new TextView(this);
        label.setText("سازنده");
        label.setTextColor(MUTED);
        label.setTextSize(13);
        label.setGravity(Gravity.RIGHT);
        root.addView(label);

        creatorDisplay = new TextView(this);
        creatorDisplay.setText(creatorName.isEmpty() ? "در حال دریافت اطلاعات..." : creatorName);
        creatorDisplay.setTextColor(Color.WHITE);
        creatorDisplay.setTextSize(19);
        creatorDisplay.setTypeface(Typeface.DEFAULT_BOLD);
        creatorDisplay.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams creatorParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(55));
        root.addView(creatorDisplay, creatorParams);

        TextView message = new TextView(this);
        message.setText("امکانات این بخش در حال توسعه است و به زودی منتشر خواهد شد.");
        message.setTextColor(MUTED);
        message.setTextSize(15);
        message.setGravity(Gravity.RIGHT);
        message.setLineSpacing(dp(7), 1f);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        messageParams.topMargin = dp(14);
        root.addView(message, messageParams);

        TextView version = new TextView(this);
        version.setText("تلفن هوشمند  •  نسخه " + BuildConfig.VERSION_NAME);
        version.setTextColor(Color.rgb(90, 94, 103));
        version.setTextSize(11);
        version.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(version, versionParams);

        setContentView(root);
    }

    private void loadCreatorName() {
        new Thread(() -> {
            try {
                String url = SUPABASE_URL
                        + "/rest/v1/th_app_settings?select=creator_first_name,creator_last_name&id=eq.1";
                JSONArray rows = requestJsonArray(url);
                if (rows.length() > 0) {
                    JSONObject row = rows.getJSONObject(0);
                    String first = row.optString("creator_first_name", "").trim();
                    String last = row.optString("creator_last_name", "").trim();
                    creatorName = (first + " " + last).trim();
                }
                runOnUiThread(() -> {
                    if (creatorDisplay != null && infoScreenVisible) {
                        creatorDisplay.setText(creatorName.isEmpty() ? "نام سازنده ثبت نشده است" : creatorName);
                    }
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (creatorDisplay != null && infoScreenVisible) {
                        creatorDisplay.setText("نام سازنده در دسترس نیست");
                    }
                });
            }
        }).start();
    }

    private void checkForUpdates() {
        new Thread(() -> {
            try {
                String url = SUPABASE_URL
                        + "/rest/v1/th_app_releases?select=version_name,version_code,release_notes,update_policy,apk_object_path,min_supported_version_code"
                        + "&is_published=eq.true&order=version_code.desc&limit=1";
                JSONArray rows = requestJsonArray(url);
                if (rows.length() == 0) return;

                JSONObject release = rows.getJSONObject(0);
                int latestCode = release.optInt("version_code", 0);
                if (latestCode <= BuildConfig.VERSION_CODE) return;

                String versionName = release.optString("version_name", "نسخه جدید");
                String notes = release.optString("release_notes", "");
                String policy = release.optString("update_policy", "optional");
                String objectPath = release.optString("apk_object_path", "");

                runOnUiThread(() -> showUpdateDialog(versionName, notes, policy, objectPath));
            } catch (Exception ignored) {
                // Update checks are best-effort; the dialer remains usable offline.
            }
        }).start();
    }

    private JSONArray requestJsonArray(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(12000);
        connection.setRequestProperty("apikey", SUPABASE_KEY);
        connection.setRequestProperty("Accept", "application/json");
        int status = connection.getResponseCode();
        InputStream input = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
        byte[] bytes = readAll(input);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IllegalStateException("HTTP " + status);
        return new JSONArray(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
    }

    private void showUpdateDialog(String versionName, String notes, String policy, String objectPath) {
        if (isFinishing() || updateDialogShown || objectPath.isEmpty()) return;
        updateDialogShown = true;
        boolean mandatory = "mandatory".equalsIgnoreCase(policy);
        String message = "نسخه " + versionName + " منتشر شده است.";
        if (!notes.trim().isEmpty()) message += "\n\n" + notes;

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(mandatory ? "بروزرسانی ضروری" : "بروزرسانی جدید")
                .setMessage(message)
                .setPositiveButton("دانلود و نصب", (dialog, which) -> downloadAndInstall(objectPath));
        if (!mandatory) {
            builder.setNegativeButton("بعداً", (dialog, which) -> updateDialogShown = false);
        }
        AlertDialog dialog = builder.create();
        dialog.setCancelable(!mandatory);
        dialog.setCanceledOnTouchOutside(!mandatory);
        dialog.show();
    }

    private void downloadAndInstall(String objectPath) {
        ProgressDialog progress = new ProgressDialog(this);
        progress.setMessage("در حال دریافت بروزرسانی...");
        progress.setCancelable(false);
        progress.show();

        new Thread(() -> {
            File target = null;
            Exception failure = null;
            try {
                String[] parts = objectPath.split("/");
                StringBuilder encoded = new StringBuilder();
                for (String part : parts) {
                    if (encoded.length() > 0) encoded.append("/");
                    encoded.append(Uri.encode(part));
                }
                URL url = new URL(SUPABASE_URL + "/storage/v1/object/public/"
                        + APK_BUCKET + "/" + encoded);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(60000);
                connection.setRequestMethod("GET");
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new IllegalStateException("HTTP " + status);

                File dir = new File(getExternalFilesDir(null), "updates");
                if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Cannot create update directory");
                target = new File(dir, "telefon-hooshmand-update.apk");
                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    output.flush();
                }
                connection.disconnect();
                if (target.length() < 1024) throw new IllegalStateException("Downloaded APK is too small");
            } catch (Exception e) {
                failure = e;
            }

            File downloaded = target;
            Exception error = failure;
            runOnUiThread(() -> {
                if (progress.isShowing()) progress.dismiss();
                if (error != null || downloaded == null) {
                    updateDialogShown = false;
                    Toast.makeText(this, "دریافت بروزرسانی ناموفق بود.", Toast.LENGTH_LONG).show();
                    return;
                }
                pendingUpdateFile = downloaded;
                if (!canInstallPackages()) {
                    new AlertDialog.Builder(this)
                            .setTitle("اجازه نصب برنامه")
                            .setMessage("برای نصب بروزرسانی، اجازه نصب برنامه از این منبع را فعال کنید.")
                            .setPositiveButton("تنظیمات", (d, w) -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + getPackageName()));
                                    startActivity(intent);
                                }
                            })
                            .setNegativeButton("انصراف", (d, w) -> updateDialogShown = false)
                            .show();
                } else {
                    pendingUpdateFile = null;
                    installApk(downloaded);
                }
            });
        }).start();
    }

    private boolean canInstallPackages() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls();
    }

    private void installApk(File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            updateDialogShown = false;
            Toast.makeText(this, "باز کردن نصب‌کننده اندروید ناموفق بود.", Toast.LENGTH_LONG).show();
        }
    }

    private byte[] readAll(InputStream input) throws Exception {
        try (InputStream in = input; java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
