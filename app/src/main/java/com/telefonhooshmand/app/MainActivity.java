package com.telefonhooshmand.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(8, 9, 12);
    private static final int KEY_BG = Color.rgb(21, 23, 29);
    private static final int RED = Color.rgb(255, 38, 53);
    private static final int MUTED = Color.rgb(137, 143, 154);

    private final StringBuilder enteredNumber = new StringBuilder();
    private TextView numberDisplay;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        window.getDecorView().setSystemUiVisibility(0);
        setContentView(createScreen());
        refreshNumber();
    }

    private View createScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(22), dp(15), dp(22), dp(17));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("تلفن هوشمند");
        title.setTextColor(Color.WHITE);
        title.setTextSize(21);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView version = new TextView(this);
        version.setText("v1.0.0");
        version.setTextColor(MUTED);
        version.setTextSize(11);
        version.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        header.addView(version, new LinearLayout.LayoutParams(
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
        accentParams.bottomMargin = dp(8);
        root.addView(accent, accentParams);

        LinearLayout displayArea = new LinearLayout(this);
        displayArea.setGravity(Gravity.CENTER);
        displayArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams displayParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(112));
        displayParams.bottomMargin = dp(8);
        root.addView(displayArea, displayParams);

        numberDisplay = new TextView(this);
        numberDisplay.setTextColor(Color.WHITE);
        numberDisplay.setTextSize(38);
        numberDisplay.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        numberDisplay.setGravity(Gravity.CENTER);
        numberDisplay.setTextDirection(View.TEXT_DIRECTION_LTR);
        numberDisplay.setLetterSpacing(0.10f);
        displayArea.addView(numberDisplay, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(66)));

        TextView hint = new TextView(this);
        hint.setText("شماره را وارد کنید");
        hint.setTextColor(MUTED);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        displayArea.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));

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
        String[][] letters = {
                {"", "ABC", "DEF"},
                {"GHI", "JKL", "MNO"},
                {"PQRS", "TUV", "WXYZ"},
                {"", "+", "حذف"}
        };

        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r < keys.length - 1) rowParams.bottomMargin = dp(11);
            keypad.addView(row, rowParams);

            for (int c = 0; c < keys[r].length; c++) {
                final String key = keys[r][c];
                TextView button = createKey(key, letters[r][c]);
                LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) keyParams.leftMargin = dp(7);
                if (c < 2) keyParams.rightMargin = dp(7);
                row.addView(button, keyParams);
                button.setOnClickListener(v -> onKeyPressed(key));
            }
        }
        return root;
    }

    private TextView createKey(String digit, String letters) {
        TextView key = new TextView(this);
        key.setGravity(Gravity.CENTER);
        key.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        key.setTextColor(digit.equals("⌫") ? RED : Color.WHITE);
        key.setTextSize(digit.equals("⌫") ? 27 : 28);
        key.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        key.setIncludeFontPadding(false);
        key.setElevation(dp(3));
        key.setBackground(keyBackground(digit.equals("⌫")));
        key.setText(letters.isEmpty() ? digit : digit + "\n" + letters);
        key.setLineSpacing(dp(2), 0.9f);
        key.setContentDescription(digit.equals("⌫") ? "حذف آخر رقم" : "عدد " + digit);
        key.setFocusable(true);
        return key;
    }

    private GradientDrawable keyBackground(boolean delete) {
        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(25, 27, 34), KEY_BG});
        shape.setCornerRadius(dp(23));
        shape.setStroke(dp(1), delete ? Color.rgb(145, 30, 43) : Color.rgb(54, 35, 40));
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

        if (!key.matches("[0-9]") || enteredNumber.length() >= 15) return;
        enteredNumber.append(key);
        refreshNumber();

        String value = enteredNumber.toString();
        if (value.equals("110")) {
            launchTarget(true);
        } else if (value.equals("86")) {
            launchTarget(false);
        }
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

    private void refreshNumber() {
        if (numberDisplay == null) return;
        numberDisplay.setText(enteredNumber.length() == 0 ? "— — —" : enteredNumber.toString());
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
