package com.telefonhooshmand.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import com.telefonhooshmand.app.network.JsonApi;
import com.telefonhooshmand.app.updates.ReleasePolicy;
import com.telefonhooshmand.app.security.FileIntegrity;
import com.telefonhooshmand.app.utils.ActivityWorkers;
import com.telefonhooshmand.app.storage.BackupStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String SUPABASE_URL = BuildConfig.TH_OFFLINE_TEST ? "https://127.0.0.1:1" : "https://efibfevyiepkwpnobaro.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW";
    private static final String APK_BUCKET = "telefon-hooshmand-apks";
    private static final String SUPPORT_FUNCTION = SUPABASE_URL + "/functions/v1/th-support";
    private static final String TELEMETRY_FUNCTION = SUPABASE_URL + "/functions/v1/th-app-telemetry";
    private static final int REQUEST_CONTACTS = 4101;
    private static final int REQUEST_RESTORE = 4102;
    private static final int REQUEST_INSTALL_PERMISSION = 4103;
    private static final int REQUEST_NOTIFICATIONS = 4105;
    private static final int REQUEST_VOICE_MIC = 4106;
    private static final int REQUEST_PERSONAL_FILE = 4108;
    private String pendingPersonalCode, pendingPersonalOldCode;
    private static final String ANNOUNCEMENT_CHANNEL = "telefon_hooshmand_announcements";

    private final JsonApi api = new JsonApi(SUPABASE_URL,SUPABASE_KEY);
    private final ActivityWorkers workers = new ActivityWorkers();
    private final java.util.concurrent.ExecutorService downloadWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private void runIo(Runnable task) {
        if(!workers.submit(task)&&!isDestroyed()&&!isFinishing())toast("درخواست‌های زیادی در حال پردازش است. دوباره تلاش کنید.");
    }
    private void postUi(Runnable task) {
        runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())task.run();});
    }
    private SharedPreferences prefs;
    private Typeface vazir, vazirBold;
    private final StringBuilder enteredNumber = new StringBuilder();
    private final ArrayList<JSONObject> contacts = new ArrayList<>();
    private JSONArray shortcuts = new JSONArray();
    private long commandRequestGeneration;
    private static final String SHORTCUTS_URL = SUPABASE_URL + "/rest/v1/th_app_shortcuts?select=code,package_name,display_name,is_active&is_active=eq.true&order=sort_order.asc";
    private TextView numberDisplay, hintDisplay, creatorDisplay;
    private String creatorName = "";
    private String appDescription = "شماره‌گیر هوشمند با طراحی مشکی و قرمز";
    private boolean supportEnabled = true;
    private long supportGeneration;
    private boolean maintenanceActive;
    private boolean voiceFeatureEnabled=true;
    private boolean shortcutFeatureEnabled=true;
    private String installId;
    private String supportToken;
    private File pendingUpdateFile;
    private boolean updateDialogShown;
    private boolean installPermissionDialogVisible;
    private boolean infoScreenVisible;
    private boolean lockPromptShown, appVerified, awaitingDevice, resumed, callException, foregroundAudio;
    private AppGate gate;
    private DeviceVault vault;
    private GroupView group;
    private boolean checkedMembership;
    private final Handler gateHandler=new Handler(Looper.getMainLooper());
    private final Runnable monitorCall=new Runnable(){
        @Override public void run(){
            callChanged();
            if(group!=null||voiceRoomClient!=null)gateHandler.postDelayed(this,2000);
        }
    };

    private boolean lockAuthenticated;
    private boolean installingUpdate;
    private static final long MAX_APK_BYTES = 150L * 1024 * 1024;
    private static final java.util.concurrent.atomic.AtomicBoolean DOWNLOAD_ACTIVE = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final int REQUEST_DEVICE_LOCK = 4104;
    private static final int REQUEST_APK_INSTALL = 4107;
    private String currentPage = "dialer";
    private ToneGenerator toneGenerator;
    private VoiceRoomClient voiceRoomClient;
    private long voiceGeneration;
    private long contactsGeneration;
    private EditText voiceCodeInput;
    private TextView voiceStatusView, voiceMicButton, voiceMicStatusView;
    private String activeVoiceCode = "";

    private int bg() {
        if (prefs.getBoolean("light_theme", false)) return Color.rgb(246,247,250);
        int style = prefs.getInt("background_style", 0);
        if (style == 1) return Color.rgb(15,17,24);
        if (style == 2) return Color.rgb(24,9,14);
        return Color.rgb(8,9,12);
    }
    private int surface() { return prefs.getBoolean("light_theme", false) ? Color.WHITE : Color.rgb(23,25,32); }
    private int surface2() { return prefs.getBoolean("light_theme", false) ? Color.rgb(235,237,242) : Color.rgb(15,17,23); }
    private int fg() { return prefs.getBoolean("light_theme", false) ? Color.rgb(24,27,34) : Color.WHITE; }
    private int muted() { return prefs.getBoolean("light_theme", false) ? Color.rgb(103,111,124) : Color.rgb(137,143,154); }
    private static final int RED = Color.rgb(240,55,72);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("telefon_hooshmand", MODE_PRIVATE);
        vault=new DeviceVault(this);
        gate=new AppGate(this,vault);
        boolean hadPreviousInstall = !prefs.getString("install_id", "").isEmpty();
        int lastSeenVersionCode = prefs.getInt("last_seen_version_code", 0);
        try {
            vazir = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Regular.ttf");
            vazirBold = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Bold.ttf");
        } catch (Exception ignored) {
            vazir = Typeface.create("sans-serif", Typeface.NORMAL);
            vazirBold = Typeface.create("sans-serif", Typeface.BOLD);
        }
        installId = prefs.getString("install_id", "");
        if (installId.isEmpty()) {
            installId = UUID.randomUUID().toString();
            prefs.edit().putString("install_id", installId).apply();
        }
        supportToken = prefs.getString("support_token", "");
        if (supportToken.isEmpty()) {
            supportToken = randomHex(32);
            prefs.edit().putString("support_token", supportToken).apply();
        }
        Window w = getWindow();
        w.setStatusBarColor(bg());
        w.setNavigationBarColor(bg());
        w.getDecorView().setSystemUiVisibility(0);
        showDialer();
        updateLockVisibility();
        loadRemoteSettings();
        loadShortcuts();
        recordTelemetry("app_opened", 0, 0, null);
        if (prefs.getBoolean("auto_updates", true)) checkForUpdates(false);
        loadAnnouncements();
        if (hadPreviousInstall && lastSeenVersionCode < BuildConfig.VERSION_CODE) {
            Handler changesHandler = new Handler(Looper.getMainLooper());
            changesHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (isFinishing() || isDestroyed()) return;
                    if ((isLockEnabled()&&!lockAuthenticated) || updateDialogShown) { changesHandler.postDelayed(this, 1500); return; }
                    showWhatsNewDialog(lastSeenVersionCode);
                }
            }, 1200);
        } else {
            prefs.edit().putInt("last_seen_version_code", BuildConfig.VERSION_CODE).apply();
        }
    }

    boolean accessGranted(){return !isLockEnabled()||lockAuthenticated;}
    private boolean hasLiveCall(){
        return (group!=null&&group.live())||(voiceRoomClient!=null&&voiceRoomClient.isConnected());
    }
    void callChanged(){
        boolean live=hasLiveCall();
        if(live&&!foregroundAudio&&resumed&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            try{
                androidx.core.content.ContextCompat.startForegroundService(this,new Intent(this,CallService.class));
                foregroundAudio=true;
            }catch(RuntimeException e){toast("ادامهٔ صدا در پس‌زمینه ممکن نیست.");}
        }
        if(!live&&foregroundAudio){stopService(new Intent(this,CallService.class));foregroundAudio=false;}
        if(!live&&callException){
            callException=false;
            lockAuthenticated=false;appVerified=false;
            updateLockVisibility();
            if(resumed)requireAccess();
        }
    }
    private void requireAccess(){
        if(!resumed||accessGranted()||lockPromptShown||installingUpdate||isFinishing()||isDestroyed())return;
        if(vault.enabled()&&!appVerified){
            lockPromptShown=true;
            gate.verify(true,()->{
                lockPromptShown=false;appVerified=true;
                if(!prefs.getBoolean("biometric_lock",false)){
                    lockAuthenticated=true;updateLockVisibility();restoreMembership();
                    if("personal_commands".equals(currentPage))showPersonalCommands();
                    loadAnnouncements();
                    if(prefs.getBoolean("auto_updates",true))checkForUpdates(false);
                }else requireAccess();
            });
        }else showDeviceLock();
    }
    @Override protected void onResume() {
        super.onResume();resumed=true;
        callChanged();updateLockVisibility();requireAccess();restoreMembership();
        if (accessGranted()&&pendingUpdateFile != null && pendingUpdateFile.exists() && canInstallPackages()) {
            File f = pendingUpdateFile;
            pendingUpdateFile = null;
            installApk(f);
        }
    }
    @Override protected void onPause() {
        resumed=false;commandRequestGeneration++;
        gate.cancel();
        if(!awaitingDevice)lockPromptShown=false;
        if(isLockEnabled()){
            callException=lockAuthenticated&&hasLiveCall();
            if(!callException){lockAuthenticated=false;if(!awaitingDevice)appVerified=false;}
            updateLockVisibility();
        }
        if(!hasLiveCall()&&voiceRoomClient!=null&&voiceRoomClient.isMicEnabled())voiceRoomClient.setMicEnabled(false);
        super.onPause();
    }
    private boolean isLockEnabled() {
        return prefs!=null&&(prefs.getBoolean("biometric_lock",false)||vault!=null&&vault.enabled());
    }
    private void restoreMembership(){
        if(checkedMembership||!resumed||!accessGranted()||BuildConfig.TH_OFFLINE_TEST)return;
        checkedMembership=true;
        runIo(()->{
            try{
                String state=vault.read("membership");
                if(!state.isEmpty()&&!new JSONObject(state).isNull("last")){
                    postUi(()->{
                        if(resumed&&accessGranted()&&"dialer".equals(currentPage)&&enteredNumber.length()==0
                            &&group==null&&!maintenanceActive&&voiceFeatureEnabled&&!updateDialogShown)openGroup();
                    });
                }
            }catch(Exception e){postUi(()->toast("بازگرداندن عضویت محفوظ ممکن نشد."));}
        });
    }
    private void openGroup(){
        if(!accessGranted())return;
        if (group!=null) return;
        currentPage="group";group=new GroupView(this,vault);
        setContentView(group.web);
        updateLockVisibility();
        gateHandler.removeCallbacks(monitorCall);gateHandler.post(monitorCall);
    }
    void exitGroup(){
        GroupView old=group;group=null;
        if(old!=null)old.destroy();
        showVoiceRoomMenu();
        callChanged();
        updateLockVisibility();
    }

    private void updateLockVisibility() {
        View content = findViewById(android.R.id.content);
        boolean locked = isLockEnabled() && !lockAuthenticated;
        if (isLockEnabled()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (content != null) content.setVisibility(locked ? View.INVISIBLE : View.VISIBLE);
    }

    @Override public void onBackPressed() {
        if(!accessGranted())return;
        if(group!=null){group.web.evaluateJavascript("document.getElementById('back').click()",null);return;}
        if (currentPage != null && currentPage.startsWith("voice_")) {
            confirmLeaveVoiceRoom();
        } else if ("support_thread".equals(currentPage)) {
            showSupportScreen();
        } else if (!"dialer".equals(currentPage)) {
            showDialer();
        } else if (enteredNumber.length() > 0) {
            enteredNumber.setLength(0);
            refreshNumber();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(group!=null)group.result(requestCode,resultCode,data);
        if (requestCode == REQUEST_PERSONAL_FILE) {
            handlePersonalFileResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_RESTORE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            restoreBackup(data.getData());
        }
        if (requestCode == REQUEST_INSTALL_PERMISSION && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (canInstallPackages() && pendingUpdateFile != null) {
                File f = pendingUpdateFile;
                pendingUpdateFile = null;
                installApk(f);
            } else if (pendingUpdateFile != null) {
                showInstallPermissionGuide();
            }
        }
        if (requestCode == REQUEST_DEVICE_LOCK) {
            if(!awaitingDevice)return;
            awaitingDevice=false;lockPromptShown = false;
            lockAuthenticated = resultCode == RESULT_OK && (!vault.enabled()||appVerified);
            updateLockVisibility();
            if (!lockAuthenticated) { finish(); return; }
            if ("personal_commands".equals(currentPage)) showPersonalCommands();
            loadAnnouncements();
            if(prefs.getBoolean("auto_updates",true))checkForUpdates(false);
        }
        if (requestCode == REQUEST_APK_INSTALL) {
            installingUpdate = false;
            updateDialogShown = false;
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if(group!=null)group.permission(requestCode,results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED);
        if (requestCode == REQUEST_VOICE_MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                if (voiceRoomClient != null && "voice_call".equals(currentPage)) voiceRoomClient.setMicEnabled(true);
            } else {
                showVoicePermissionSettingsGuide();
            }
        }
        if (requestCode == REQUEST_CONTACTS) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) showContactsScreen();
            else toast("برای نمایش مخاطبین، اجازه دسترسی به مخاطبین لازم است.");
        }
        if (requestCode == REQUEST_NOTIFICATIONS && (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED)) {
            prefs.edit().putBoolean("announcements_enabled", false).apply();
            toast("اجازه اعلان‌ها داده نشد؛ اعلان‌های برنامه غیرفعال شدند.");
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String fontName() { return "Vazirmatn"; }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(bold ? vazirBold : vazir);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        t.setIncludeFontPadding(true);
        return t;
    }
    private GradientDrawable rounded(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }
    private GradientDrawable circle(boolean delete) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{surface(), surface2()});
        d.setShape(GradientDrawable.OVAL);
        d.setStroke(dp(1), delete ? RED : (prefs.getBoolean("light_theme", false) ? Color.rgb(220,222,228) : Color.rgb(62,39,45)));
        return d;
    }
    private TextView actionButton(String label, boolean primary, Runnable action) {
        TextView b = text(label, 14, primary ? Color.WHITE : fg(), true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setBackground(rounded(primary ? RED : surface(), primary ? RED : (prefs.getBoolean("light_theme", false) ? Color.rgb(218,221,228) : Color.rgb(58,62,72)), 14));
        b.setOnClickListener(v -> action.run());
        b.setFocusable(true);
        return b;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private LinearLayout verticalRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(bg());
        root.setPadding(dp(18), dp(14), dp(18), dp(18));
        return root;
    }
    private void addHeader(LinearLayout root, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Runnable backAction = currentPage != null && currentPage.startsWith("voice_") ? this::confirmLeaveVoiceRoom : ("support_thread".equals(currentPage) ? this::showSupportScreen : this::showDialer);
        TextView back = actionButton("‹", false, backAction);
        back.setTextSize(25);
        row.addView(back, new LinearLayout.LayoutParams(dp(46), dp(44)));
        TextView heading = text(title, 19, fg(), true);
        heading.setPadding(dp(12), 0, dp(12), 0);
        row.addView(heading, new LinearLayout.LayoutParams(0, dp(48), 1f));
        TextView home = actionButton("شماره‌گیر", false, currentPage != null && currentPage.startsWith("voice_") ? this::confirmLeaveVoiceRoom : this::showDialer);
        home.setTextSize(11);
        row.addView(home);
        root.addView(row);
        View line = new View(this);
        line.setBackgroundColor(RED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(54), dp(2));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(10);
        root.addView(line, lp);
    }
    private ScrollView scroll(LinearLayout root) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(false);
        root.addView(s, new LinearLayout.LayoutParams(-1, 0, 1f));
        return s;
    }
    private LinearLayout column(ScrollView scroll) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(5), 0, dp(16));
        scroll.addView(c);
        return c;
    }
    private void addGap(LinearLayout box, int height) {
        View v = new View(this);
        box.addView(v, new LinearLayout.LayoutParams(1, dp(height)));
    }
    private void addText(LinearLayout box, String value, int size, int color, boolean bold) {
        TextView t = text(value, size, color, bold);
        t.setPadding(dp(2), dp(5), dp(2), dp(5));
        box.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }
    private void addButton(LinearLayout box, String label, boolean primary, Runnable action) {
        TextView b = actionButton(label, primary, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(7);
        p.bottomMargin = dp(4);
        box.addView(b, p);
    }
    private String displayDigits(String s) {
        int mode = prefs.getInt("digit_style", 0);
        if (mode == 0) return s.replace('0','۰').replace('1','۱').replace('2','۲').replace('3','۳').replace('4','۴').replace('5','۵').replace('6','۶').replace('7','۷').replace('8','۸').replace('9','۹');
        if (mode == 1) return s.replace('0','٠').replace('1','١').replace('2','٢').replace('3','٣').replace('4','٤').replace('5','٥').replace('6','٦').replace('7','٧').replace('8','٨').replace('9','٩');
        return s;
    }
    private String asciiDigits(String s) {
        return DialerInput.normalizeDigits(s);
    }

    private void showDialer() {
        currentPage = "dialer";
        infoScreenVisible = false;
        setContentView(createDialerScreen());
        refreshNumber();
    }
    private View createDialerScreen() {
        LinearLayout root = verticalRoot();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView menu = actionButton("☰", false, this::showMenuDialog);
        menu.setTextSize(22);
        header.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(46)));
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView title = text("تلفن هوشمند", 19, fg(), true);
        titleBox.addView(title);
        TextView version = text("نسخه " + BuildConfig.VERSION_NAME, 10, muted(), false);
        titleBox.addView(version);
        TextView iranClock = text("", 11, muted(), false);
        iranClock.setGravity(Gravity.RIGHT);
        iranClock.setTextDirection(View.TEXT_DIRECTION_RTL);
        final Runnable refreshIranClock = new Runnable() {
            @Override public void run() {
                if (!iranClock.isAttachedToWindow()) return;
                long now = System.currentTimeMillis();
                try {
                    iranClock.setText("ساعت ایران: " + displayDigits(IranClock.format(now)));
                } catch (IllegalArgumentException ex) {
                    iranClock.setText("تاریخ دستگاه معتبر نیست");
                }
                iranClock.postDelayed(this, 60000L - ((now % 60000L + 60000L) % 60000L));
            }
        };
        iranClock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { refreshIranClock.run(); }
            @Override public void onViewDetachedFromWindow(View v) { iranClock.removeCallbacks(refreshIranClock); }
        });
        titleBox.addView(iranClock);
        header.addView(titleBox);
        root.addView(header);
        View accent = new View(this);
        accent.setBackground(rounded(RED, RED, 2));
        LinearLayout.LayoutParams accentP = new LinearLayout.LayoutParams(-1, dp(2));
        accentP.topMargin = dp(8);
        accentP.bottomMargin = dp(5);
        root.addView(accent, accentP);

        LinearLayout displayArea = new LinearLayout(this);
        displayArea.setGravity(Gravity.CENTER);
        displayArea.setOrientation(LinearLayout.VERTICAL);
        root.addView(displayArea, new LinearLayout.LayoutParams(-1, dp(94)));
        numberDisplay = text("", 38, fg(), false);
        numberDisplay.setGravity(Gravity.CENTER);
        numberDisplay.setTextDirection(View.TEXT_DIRECTION_LTR);
        numberDisplay.setSingleLine(true);
        numberDisplay.setHorizontallyScrolling(true);
        displayArea.addView(numberDisplay, new LinearLayout.LayoutParams(-1, dp(58)));
        hintDisplay = text("شماره را وارد کنید", 11, muted(), false);
        hintDisplay.setGravity(Gravity.CENTER);
        displayArea.addView(hintDisplay, new LinearLayout.LayoutParams(-1, dp(22)));

        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(keypad, new LinearLayout.LayoutParams(-1, 0, 1f));
        String[][] keys = {{"1","2","3"},{"4","5","6"},{"7","8","9"},{"*","0","⌫"}};
        int keySize = prefs.getInt("key_size", 70);
        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (r < 3) rp.bottomMargin = dp(4);
            keypad.addView(row, rp);
            for (int c = 0; c < 3; c++) {
                String k = keys[r][c];
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1f);
                cp.leftMargin = dp(3); cp.rightMargin = dp(3);
                row.addView(cell, cp);
                TextView button = text(k, "⌫".equals(k) ? 24 : 28, "⌫".equals(k) ? RED : fg(), false);
                button.setGravity(Gravity.CENTER);
                button.setTextDirection(View.TEXT_DIRECTION_LTR);
                button.setIncludeFontPadding(false);
                button.setElevation(dp(3));
                button.setBackground(circle("⌫".equals(k)));
                FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(keySize), dp(keySize), Gravity.CENTER);
                cell.addView(button, bp);
                button.setOnClickListener(v -> onKeyPressed(k));
                button.setOnLongClickListener(v -> {
                    if ("⌫".equals(k)) { enteredNumber.setLength(0); refreshNumber(); return true; }
                    if ("0".equals(k)) { onKeyPressed("+"); return true; }
                    if ("*".equals(k)) { onKeyPressed("#"); return true; }
                    return false;
                });
            }
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        actions.setGravity(Gravity.CENTER);
        TextView call = actionButton("تماس عادی", true, this::dialEnteredNumber);
        actions.addView(call, new LinearLayout.LayoutParams(0, dp(48), 1f));
        TextView command = actionButton("اجرای فرمان", false, this::executeEnteredCommand);
        actions.addView(command, new LinearLayout.LayoutParams(0, dp(48), 1f));
        TextView clear = actionButton("پاک‌کردن", false, () -> { enteredNumber.setLength(0); refreshNumber(); });
        LinearLayout.LayoutParams clearP = new LinearLayout.LayoutParams(0, dp(48), 1f);
        clearP.rightMargin = dp(8);
        actions.addView(clear, clearP);
        LinearLayout.LayoutParams actionP = new LinearLayout.LayoutParams(-1, dp(52));
        actionP.topMargin = dp(8);
        root.addView(actions, actionP);
        return root;
    }
    private void onKeyPressed(String key) {
        commandRequestGeneration++;
        if ("⌫".equals(key)) {
            if (enteredNumber.length() > 0) enteredNumber.deleteCharAt(enteredNumber.length() - 1);
            refreshNumber();
            return;
        }
        key = asciiDigits(key);
        if (!DialerInput.appendKey(enteredNumber, key)) return;
        refreshNumber();
        if (prefs.getBoolean("vibration", true)) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v != null && v.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(18, 35));
                    else v.vibrate(18);
                }
            } catch (Exception ignored) {}
        }
        if (prefs.getBoolean("key_sound", false)) {
            try {
                if (toneGenerator == null) toneGenerator = new ToneGenerator(AudioManager.STREAM_DTMF, 35);
                toneGenerator.startTone(ToneGenerator.TONE_DTMF_0 + (key.charAt(0) >= '0' && key.charAt(0) <= '9' ? key.charAt(0) - '0' : 0), 65);
            } catch (Exception ignored) {}
        }
    }

    private boolean isEmergencyNumber(String number) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.telephony.TelephonyManager tm = getSystemService(android.telephony.TelephonyManager.class);
                if (tm != null && tm.isEmergencyNumber(number)) return true;
            }
        } catch (RuntimeException ignored) { /* Fall back to the legacy platform detector. */ }
        return android.telephony.PhoneNumberUtils.isEmergencyNumber(number);
    }

    private void executeEnteredCommand() {
        if (!accessGranted()) return;
        final long request = ++commandRequestGeneration;
        String value = asciiDigits(enteredNumber.toString()).trim();
        if (value.isEmpty()) { toast("ابتدا کد فرمان را وارد کنید."); return; }
        // A bare emergency number always opens the system dialer. An explicit * prefix
        // disambiguates legacy numeric commands that overlap emergency numbers.
        if (DialerInput.shouldDialEmergency(value, this::isEmergencyNumber)) { dialEnteredNumber(); return; }
        value = DialerInput.commandCode(value, this::isEmergencyNumber);
        if ("1395".equals(value)) {
            if(maintenanceActive||!voiceFeatureEnabled){toast("مکالمه صوتی موقتاً در دسترس نیست.");return;}
            addHistory(value, "ورود به مکالمه بی‌سیم");
            enteredNumber.setLength(0);
            refreshNumber();
            showVoiceRoomMenu();
            return;
        }
        if (isBuiltInCommand(value)) { executeSystemCommand(value); return; }
        if (!value.matches("[0-9*#]{1,12}")) { toast("کد فرمان نامعتبر است."); return; }
        // Remote commands are authoritative only after a fresh server response.
        // Never fall back to hardcoded package shortcuts if an administrator disables one.
        final String code = value;
        final String original = enteredNumber.toString();
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (network != null && network.getActiveNetwork() == null) {
            if (!executePersonalCommand(code)) toast("برای اجرای کدهای راه دور، اتصال به سامانه لازم است.");
            return;
        }
        runIo(()->{
            try {
                JSONArray rows = loadReservedShortcuts(false);
                postUi(() -> {
                    if (!isCurrentCommand(request, original)) return;
                    rememberRemoteReservations(rows);
                    if (isKnownRemoteCode(code)) {
                        if (personalCommands().has(code)) toast("این کد شخصی با فرمان سامانه تداخل دارد؛ آن را تغییر دهید.");
                        String packageName = findShortcut(code);
                        if (maintenanceActive || !shortcutFeatureEnabled || packageName == null) toast("کد سامانه موقتاً غیرفعال یا غیرمجاز است.");
                        else launchTarget(packageName, code);
                    } else if (!executePersonalCommand(code)) {
                        toast("کد فرمان فعال یا مجاز نیست.");
                    }
                });
            } catch (Exception e) {
                postUi(() -> {
                    if (!isCurrentCommand(request, original)) return;
                    if (!executePersonalCommand(code)) toast("برای اجرای کدهای راه دور، اتصال به سامانه لازم است.");
                });
            }
        });
    }

    private boolean isCurrentCommand(long request, String original) {
        return request == commandRequestGeneration && !isFinishing() && !isDestroyed()
                && (!isLockEnabled() || lockAuthenticated)
                && "dialer".equals(currentPage) && original.equals(enteredNumber.toString());
    }

    private boolean isBuiltInCommand(String code) {
        return "1395".equals(code) || (code.matches("1(?:0[0-9]|1[1-9]|2[0-7])"));
    }

    private String findShortcut(String code) {
        if (isBuiltInCommand(code)) return null;
        for (int i = 0; i < shortcuts.length(); i++) {
            JSONObject item = shortcuts.optJSONObject(i);
            if (item != null && item.optBoolean("is_active", false) && code.equals(item.optString("code"))) {
                String pkg = item.optString("package_name", "");
                if (isAllowedPackage(pkg)) return pkg;
            }
        }
        return null;
    }
    private boolean isAllowedPackage(String pkg) {
        return "com.gptyar.application".equals(pkg) || "com.activision.callofduty.shooter".equals(pkg) || "com.garena.game.codm".equals(pkg);
    }
    private void refreshNumber() {
        if (numberDisplay == null || hintDisplay == null) return;
        numberDisplay.setText(displayDigits(enteredNumber.toString()));
        int len = enteredNumber.length();
        float size = Math.max(17f, 38f - Math.max(0, len - 12) * 1.05f);
        numberDisplay.setTextSize(size);
        hintDisplay.setVisibility(len == 0 ? View.VISIBLE : View.INVISIBLE);
    }
    private void launchTarget(String packageName, String code) {
        PackageManager pm = getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(packageName);
        if (launch == null && "com.activision.callofduty.shooter".equals(packageName)) {
            launch = pm.getLaunchIntentForPackage("com.garena.game.codm");
        }
        if (launch == null) {
            toast("برنامه مقصد نصب نیست یا در این دستگاه در دسترس نیست.");
            enteredNumber.setLength(0);
            refreshNumber();
            return;
        }
        addHistory(code, "اجرای برنامه");
        enteredNumber.setLength(0);
        refreshNumber();
        try { startActivity(launch); }
        catch (Exception e) { toast("باز کردن برنامه ناموفق بود."); }
    }
    private void dialEnteredNumber() {
        String number = asciiDigits(enteredNumber.toString()).trim();
        if (number.isEmpty()) { toast("ابتدا شماره را وارد کنید."); return; }
        addHistory(number, "بازکردن شماره‌گیر تلفن");
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
            startActivity(intent);
        } catch (Exception e) { toast("برنامه تماس دستگاه در دسترس نیست."); }
    }
    private void addHistory(String value, String action) {
        try {
            JSONArray a = new JSONArray(prefs.getString("history", "[]"));
            JSONArray next = new JSONArray();
            JSONObject row = new JSONObject();
            row.put("value", value); row.put("action", action); row.put("at", System.currentTimeMillis());
            next.put(row);
            for (int i = 0; i < a.length() && i < 99; i++) next.put(a.getJSONObject(i));
            prefs.edit().putString("history", next.toString()).apply();
        } catch (Exception ignored) {}
    }
    private void showMenuDialog() {
        if (!accessGranted()) return;
        String[] options = {"راهنمای کدهای دستوری", "تنظیمات", "اطلاعات سازنده", "مخاطبین", "علاقه‌مندی‌ها", "سوابق شماره‌گیری", "مرکز پشتیبانی", "اعلان‌ها", "بررسی بروزرسانی", "کدهای شخصی برنامه و فایل"};
        new AlertDialog.Builder(this).setTitle("تلفن هوشمند").setItems(options, (d, which) -> {
            switch (which) {
                case 0: showCommandGuide(); break;
                case 1: showSettingsScreen(); break;
                case 2: showInfoScreen(); break;
                case 3: openContacts(); break;
                case 4: showFavoritesScreen(); break;
                case 5: showHistoryScreen(); break;
                case 6: showSupportScreen(); break;
                case 7: showAnnouncementsScreen(); break;
                case 8: checkForUpdates(true); break;
                case 9: showPersonalCommands(); break;
            }
        }).show();
    }



    private JSONObject personalCommands() {
        try { return new JSONObject(prefs.getString("personal_commands_v1", "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    private boolean isKnownRemoteCode(String code) {
        try {
            JSONArray a = new JSONArray(prefs.getString("personal_remote_reserved_v1", "[]"));
            for (int i = 0; i < a.length(); i++) if (code.equals(a.optString(i))) return true;
        } catch (Exception ignored) {}
        return false;
    }

    private JSONArray loadReservedShortcuts(boolean registering) throws Exception {
        JSONArray active=requestJsonArray(SHORTCUTS_URL);
        JSONObject request=new JSONObject().put("action","android_codes");
        JSONArray all;
        try{all=api.post(SUPABASE_URL+"/functions/v1/th-personal-codes",request).getJSONArray("codes");}
        catch(Exception unavailable){
            if(registering)throw unavailable;
            all=new JSONArray(prefs.getString("personal_remote_reserved_v1","[]"));
        }
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        for(int i=0;i<active.length();i++)seen.add(active.getJSONObject(i).getString("code"));
        for(int i=0;i<all.length();i++){
            String code=all.getString(i);
            if(seen.add(code))active.put(new JSONObject().put("code",code).put("is_active",false));
        }
        return active;
    }

    private void rememberRemoteReservations(JSONArray rows) {
        shortcuts = rows;
        JSONArray codes = new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && row.optString("code").matches("[0-9*#]{1,12}")) codes.put(row.optString("code"));
        }
        prefs.edit().putString("personal_remote_reserved_v1", codes.toString()).apply();
    }

    private boolean executePersonalCommand(String code) {
        JSONObject entry = personalCommands().optJSONObject(code);
        if (entry == null) return false;
        if (!PersonalCommandPolicy.mayUseLocal(code, this::isEmergencyNumber, isKnownRemoteCode(code), true)) {
            toast("این کد با فرمان سامانه یا شماره اضطراری تداخل دارد؛ آن را تغییر دهید.");
            return true;
        }
        if (isLockEnabled() && !lockAuthenticated) return true;
        try {
            if ("app".equals(entry.optString("type"))) {
                String pkg = entry.optString("target");
                Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
                if (intent == null || getPackageName().equals(pkg)) throw new IllegalStateException();
                startActivity(intent);
                addHistory(code, "اجرای برنامه شخصی");
            } else if ("file".equals(entry.optString("type"))) {
                Uri uri = Uri.parse(entry.optString("target"));
                if (!"content".equals(uri.getScheme())) throw new SecurityException();
                boolean permitted = false;
                for (android.content.UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                    if (uri.equals(permission.getUri()) && permission.isReadPermission()) permitted = true;
                }
                if (!permitted) throw new SecurityException();
                final long request = commandRequestGeneration;
                final String original = enteredNumber.toString();
                runIo(() -> {
                    try (android.os.ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "r")) {
                        if (fd == null) throw new IllegalStateException();
                        String mime = getContentResolver().getType(uri);
                        postUi(() -> {
                            if (!isCurrentCommand(request, original) || isKnownRemoteCode(code)) return;
                            try {
                                Intent intent = new Intent(Intent.ACTION_VIEW);
                                intent.setDataAndType(uri, mime == null ? "*/*" : mime);
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(intent);
                                addHistory(code, "بازکردن فایل شخصی");
                                enteredNumber.setLength(0);
                                refreshNumber();
                            } catch (Exception e) { toast("برنامه‌ای برای بازکردن فایل موجود نیست."); }
                        });
                    } catch (Exception e) {
                        postUi(() -> { if (isCurrentCommand(request, original)) toast("فایل حذف شده یا مجوز خواندن آن لغو شده است."); });
                    }
                });
                return true;
            } else throw new IllegalStateException();
            enteredNumber.setLength(0);
            refreshNumber();
        } catch (Exception e) {
            toast("برنامه یا فایل مقصد در دسترس نیست؛ مجوز و مقصد را بررسی کنید.");
        }
        return true;
    }

    private void showPersonalCommands() {
        if (isLockEnabled() && !lockAuthenticated) return;
        currentPage = "personal_commands";
        LinearLayout root = verticalRoot();
        addHeader(root, "کدهای شخصی");
        LinearLayout list = column(scroll(root));
        addText(list, "کدهای ثبت‌شده فقط روی همین دستگاه ذخیره می‌شوند. فرمان سامانه و شماره اضطراری همیشه اولویت دارند.", 13, muted(), false);
        addButton(list, "افزودن کد برنامه", true, () -> promptPersonalCode("app", null));
        addButton(list, "افزودن کد فایل", false, () -> promptPersonalCode("file", null));
        JSONObject entries = personalCommands();
        java.util.ArrayList<String> codes = new java.util.ArrayList<>();
        Iterator<String> keys = entries.keys();
        while (keys.hasNext()) codes.add(keys.next());
        java.util.Collections.sort(codes);
        for (String code : codes) {
            JSONObject entry = entries.optJSONObject(code);
            if (entry == null) continue;
            String type = entry.optString("type");
            String label = entry.optString("label", entry.optString("target"));
            addButton(list, displayDigits(code) + " · " + label + (isKnownRemoteCode(code) ? " (تداخل با سامانه)" : ""), false,
                () -> new AlertDialog.Builder(this).setTitle(label)
                    .setItems(new String[]{"ویرایش کد و مقصد", "حذف"}, (d, w) -> {
                        if (w == 0) promptPersonalCode(type, code);
                        else new AlertDialog.Builder(this).setTitle("حذف کد؟")
                            .setPositiveButton("حذف", (dd, ww) -> deletePersonalCommand(code))
                            .setNegativeButton("انصراف", null).show();
                    }).show());
        }
        setContentView(root);
        updateLockVisibility();
    }

    private void deletePersonalCommand(String code) {
        if (isLockEnabled() && !lockAuthenticated) return;
        JSONObject entries = personalCommands();
        JSONObject old = entries.optJSONObject(code);
        entries.remove(code);
        if (prefs.edit().putString("personal_commands_v1", entries.toString()).commit()) {
            releaseUnusedFileGrant(old, entries);
            showPersonalCommands();
        } else toast("ذخیره تغییر ناموفق بود.");
    }

    private void promptPersonalCode(String type, String oldCode) {
        if (!accessGranted() || !resumed) return;
        if (!"app".equals(type) && !"file".equals(type)) return;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)});
        if (oldCode != null) input.setText(oldCode);
        new AlertDialog.Builder(this).setTitle("کد دستوری دلخواه").setView(input)
            .setPositiveButton("ادامه", (d,w) -> {
                String code = asciiDigits(input.getText().toString()).trim();
                if (!PersonalCommandPolicy.valid(code, this::isEmergencyNumber) ||
                        (personalCommands().has(code) && !code.equals(oldCode))) {
                    toast("کد نامعتبر، رزروشده یا تکراری است."); return;
                }
                // New registrations require a fresh authoritative server response.
                runIo(() -> {
                    try {
                        JSONArray rows = loadReservedShortcuts(true);
                        postUi(() -> {
                            if (!"personal_commands".equals(currentPage) || (isLockEnabled() && !lockAuthenticated)) return;
                            rememberRemoteReservations(rows);
                            if (isKnownRemoteCode(code) || (personalCommands().has(code) && !code.equals(oldCode))) {
                                toast("کد قبلاً رزرو شده است."); return;
                            }
                            if ("app".equals(type)) choosePersonalApp(code, oldCode);
                            else choosePersonalFile(code, oldCode);
                        });
                    } catch (Exception e) { postUi(() -> toast("برای ثبت یا ویرایش کد، اتصال به سامانه لازم است.")); }
                });
            }).setNegativeButton("انصراف", null).show();
    }

    private void choosePersonalApp(String code, String oldCode) {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> results = pm.queryIntentActivities(launcher, 0);
        java.util.ArrayList<android.content.pm.ResolveInfo> apps = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (android.content.pm.ResolveInfo ri : results) {
            if (ri.activityInfo != null && !getPackageName().equals(ri.activityInfo.packageName)
                    && pm.getLaunchIntentForPackage(ri.activityInfo.packageName) != null
                    && seen.add(ri.activityInfo.packageName)) apps.add(ri);
        }
        java.util.Collections.sort(apps, (a,b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        android.widget.ArrayAdapter<android.content.pm.ResolveInfo> adapter =
            new android.widget.ArrayAdapter<android.content.pm.ResolveInfo>(this, android.R.layout.simple_list_item_1, apps) {
                @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                    android.content.pm.ResolveInfo app = getItem(position);
                    TextView item = (TextView) super.getView(position, convertView, parent);
                    item.setText(app.loadLabel(pm));
                    android.graphics.drawable.Drawable icon = app.loadIcon(pm);
                    if (icon != null) icon.setBounds(0,0,dp(36),dp(36));
                    item.setCompoundDrawablesRelative(icon,null,null,null);
                    item.setCompoundDrawablePadding(dp(12));
                    return item;
                }
            };
        if (apps.isEmpty()) { toast("برنامه قابل اجرا یافت نشد."); return; }
        new AlertDialog.Builder(this).setTitle("انتخاب یک برنامه").setAdapter(adapter, (d,w) -> {
            android.content.pm.ResolveInfo app = apps.get(w);
            savePersonalCommand(code, oldCode, "app", app.activityInfo.packageName, app.loadLabel(pm).toString());
        }).setNegativeButton("انصراف", null).show();
    }

    private void choosePersonalFile(String code, String oldCode) {
        pendingPersonalCode = code;
        pendingPersonalOldCode = oldCode;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_PERSONAL_FILE); }
        catch (Exception e) { pendingPersonalCode = null; pendingPersonalOldCode = null; toast("انتخاب فایل ممکن نیست."); }
    }

    private void handlePersonalFileResult(int result, Intent data) {
        String code = pendingPersonalCode, oldCode = pendingPersonalOldCode;
        pendingPersonalCode = null; pendingPersonalOldCode = null;
        if (code == null || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { toast("فایل معتبر نیست."); return; }
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            String label = "فایل انتخاب‌شده";
            try (Cursor cursor = getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) label = cursor.getString(0);
            } catch (Exception ignored) { /* A missing display label must not leak the URI grant. */ }
            if (!savePersonalCommand(code, oldCode, "file", uri.toString(), label)) {
                JSONObject unused = new JSONObject();
                unused.put("type","file"); unused.put("target",uri.toString());
                releaseUnusedFileGrant(unused, personalCommands());
            }
        } catch (Exception e) { toast("مجوز ماندگار خواندن فایل داده نشد."); }
    }

    private boolean savePersonalCommand(String code, String oldCode, String type, String target, String label) {
        if (target == null || target.isEmpty() || target.length()>4096 || label==null || label.length()>512 ||
            (!"app".equals(type) && !"file".equals(type)) ||
            ("file".equals(type) && !"content".equals(Uri.parse(target).getScheme())) ||
            ("app".equals(type) && !target.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) return false;
        JSONObject entries = personalCommands();
        if (!PersonalCommandPolicy.valid(code, this::isEmergencyNumber) || isKnownRemoteCode(code)
                || (entries.has(code) && !code.equals(oldCode))) {
            toast("کد رزروشده یا تکراری است."); return false;
        }
        try {
            JSONObject old = oldCode == null ? null : entries.optJSONObject(oldCode);
            JSONObject entry = new JSONObject();
            entry.put("type", type); entry.put("target", target); entry.put("label", label);
            if (oldCode != null) entries.remove(oldCode);
            entries.put(code, entry);
            if (!prefs.edit().putString("personal_commands_v1", entries.toString()).commit()) throw new IllegalStateException();
            releaseUnusedFileGrant(old, entries);
            if ("personal_commands".equals(currentPage) && (!isLockEnabled() || lockAuthenticated)) showPersonalCommands();
            return true;
        } catch (Exception e) { toast("ذخیره کد ممکن نیست."); return false; }
    }

    private void releaseUnusedFileGrant(JSONObject old, JSONObject entries) {
        if (old == null || !"file".equals(old.optString("type"))) return;
        String target = old.optString("target");
        Iterator<String> keys = entries.keys();
        while (keys.hasNext()) {
            JSONObject entry = entries.optJSONObject(keys.next());
            if (entry != null && "file".equals(entry.optString("type")) && target.equals(entry.optString("target"))) return;
        }
        try { getContentResolver().releasePersistableUriPermission(Uri.parse(target), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (Exception ignored) {}
    }

    private void addCommandGuideRow(LinearLayout list, String code, String title, String detail) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(9), dp(7), dp(9), dp(7));
        row.setBackground(rounded(surface2(), prefs.getBoolean("light_theme", false) ? Color.rgb(224,226,232) : Color.rgb(50,38,43), 13));
        TextView number = text(displayDigits(code), 17, RED, true);
        number.setGravity(Gravity.CENTER);
        row.addView(number, new LinearLayout.LayoutParams(dp(72), dp(54)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(8), 0, dp(8), 0);
        labels.addView(text(title, 13, fg(), true));
        labels.addView(text(detail, 10, muted(), false));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(7);
        list.addView(row, p);
    }

    private void showCommandGuide() {
        currentPage = "commands";
        LinearLayout root = verticalRoot();
        addHeader(root, "راهنمای کدهای دستوری");
        ScrollView sc = scroll(root);
        LinearLayout list = column(sc);
        addText(list, "پس از واردکردن کد، دکمه اجرای فرمان را بزنید. شماره اضطراری بدون پیشوند به شماره‌گیر سیستم منتقل می‌شود؛ برای اجرای فرمانی که با شماره اضطراری مشترک است، ابتدا * را وارد کنید. نگه‌داشتن ۰ برای + و * برای # است. برای دیدن کدهای اختصاصی، اتصال اینترنت لازم است.", 11, muted(), false);
        addGap(list, 8);
        ArrayList<String> shown = new ArrayList<>();
        for (int i = 0; i < shortcuts.length(); i++) {
            JSONObject item = shortcuts.optJSONObject(i);
            if (item == null || !item.optBoolean("is_active", false)) continue;
            String code = item.optString("code", "");
            String pkg = item.optString("package_name", "");
            String name = item.optString("display_name", "اجرای برنامه");
            if (!code.matches("[0-9*#]{1,12}") || isBuiltInCommand(code) || !isAllowedPackage(pkg) || shown.contains(code)) continue;
            addCommandGuideRow(list, code, name, "اجرای برنامه نصب‌شده · " + pkg);
            shown.add(code);
        }
        if (!shown.contains("1395")) {
            addCommandGuideRow(list, "1395", "مکالمه بی‌سیم", "اتاق دائمی گروهی یا مکالمه دو نفره");
            shown.add("1395");
        }
        String[][] commands = {
            {"100","تنظیمات اصلی گوشی","بازکردن تنظیمات اندروید"},
            {"101","تنظیمات Wi-Fi","بازکردن پنل یا صفحه تنظیمات Wi-Fi"},
            {"102","تنظیمات بلوتوث","بازکردن تنظیمات بلوتوث"},
            {"103","اتصال اینترنت","بازکردن پنل اتصال اینترنت"},
            {"104","تنظیمات صفحه‌نمایش","بازکردن تنظیمات نمایشگر"},
            {"105","تنظیمات صدا","بازکردن پنل کنترل صدا"},
            {"106","تاریخ و ساعت","بازکردن تنظیمات تاریخ و ساعت"},
            {"107","حالت پرواز","بازکردن تنظیمات حالت پرواز؛ بدون تغییر خودکار"},
            {"108","تنظیمات موقعیت مکانی","بازکردن تنظیمات مکان؛ بدون خواندن موقعیت"},
            {"109","تنظیمات باتری","بازکردن تنظیمات باتری"},
            {"111","تنظیمات برنامه تلفن هوشمند","بازکردن صفحه اطلاعات و مجوزهای برنامه در اندروید"},
            {"112","اعلان‌های تلفن هوشمند","بازکردن تنظیمات اعلان‌های همین برنامه"},
            {"113","دوربین","اجرای برنامه دوربین دستگاه؛ بدون دسترسی مستقیم به دوربین"},
            {"114","ماشین‌حساب","اجرای ماشین‌حساب نصب‌شده"},
            {"115","مرورگر اینترنت","بازکردن صفحه اصلی Google در مرورگر"},
            {"116","شماره‌گیر سیستم","بازکردن شماره‌گیر؛ بدون برقراری تماس"},
            {"117","تقویم","اجرای برنامه تقویم نصب‌شده"},
            {"118","دسترسی‌پذیری","بازکردن تنظیمات دسترسی‌پذیری"},
            {"119","زبان و ورودی","بازکردن تنظیمات زبان"},
            {"120","حافظه دستگاه","بازکردن تنظیمات حافظه داخلی"},
            {"121","لرزش آزمایشی","لرزش کوتاه گوشی؛ با مجوز عادی VIBRATE"},
            {"122","صدای آزمایشی","پخش یک بوق کوتاه داخل برنامه"},
            {"123","مدیریت فایل‌ها","اجرای برنامه مدیریت فایل نصب‌شده"},
            {"124","گالری تصاویر","اجرای برنامه گالری نصب‌شده"},
            {"125","مخاطبین دستگاه","بازکردن برنامه مخاطبین؛ بدون خواندن داده‌ها توسط تلفن هوشمند"},
            {"126","برنامه ایمیل","اجرای برنامه ایمیل نصب‌شده"},
            {"127","نقشه‌ها","اجرای برنامه نقشه نصب‌شده؛ بدون دریافت موقعیت مکانی"}
        };
        for (String[] command : commands) {
            if (!shown.contains(command[0])) addCommandGuideRow(list, command[0], command[1], command[2]);
        }
        addGap(list, 8);
        addText(list, "برخی برنامه‌ها مانند ماشین‌حساب، تقویم یا گالری ممکن است روی دستگاه نصب نباشند. این فرمان‌ها فقط برنامه یا صفحه تنظیمات را باز می‌کنند و تنظیمات حساس را خودکار تغییر نمی‌دهند.", 10, muted(), false);
        addButton(list, "بازگشت به شماره‌گیر", true, this::showDialer);
        setContentView(root);
    }

    private void executeSystemCommand(String code) {
        Intent intent = null;
        String action = "";
        switch (code) {
            case "100":
                intent = new Intent(Settings.ACTION_SETTINGS); action = "بازکردن تنظیمات اصلی"; break;
            case "101":
                intent = Build.VERSION.SDK_INT >= 29 ? new Intent(Settings.Panel.ACTION_WIFI) : new Intent(Settings.ACTION_WIFI_SETTINGS);
                action = "بازکردن تنظیمات Wi-Fi"; break;
            case "102":
                intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); action = "بازکردن تنظیمات بلوتوث"; break;
            case "103":
                intent = Build.VERSION.SDK_INT >= 29 ? new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) : new Intent(Settings.ACTION_WIRELESS_SETTINGS);
                action = "بازکردن پنل اتصال اینترنت"; break;
            case "104":
                intent = new Intent(Settings.ACTION_DISPLAY_SETTINGS); action = "بازکردن تنظیمات نمایشگر"; break;
            case "105":
                intent = Build.VERSION.SDK_INT >= 29 ? new Intent(Settings.Panel.ACTION_VOLUME) : new Intent(Settings.ACTION_SOUND_SETTINGS);
                action = "بازکردن تنظیمات صدا"; break;
            case "106":
                intent = new Intent(Settings.ACTION_DATE_SETTINGS); action = "بازکردن تاریخ و ساعت"; break;
            case "107":
                intent = new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS); action = "بازکردن تنظیمات حالت پرواز"; break;
            case "108":
                intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS); action = "بازکردن تنظیمات موقعیت مکانی"; break;
            case "109":
                intent = new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS); action = "بازکردن تنظیمات باتری"; break;
            case "111":
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                action = "بازکردن اطلاعات برنامه"; break;
            case "112":
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                action = "بازکردن تنظیمات اعلان‌ها"; break;
            case "113":
                intent = new Intent("android.media.action.STILL_IMAGE_CAMERA"); action = "اجرای دوربین"; break;
            case "114":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR);
                action = "اجرای ماشین‌حساب"; break;
            case "115":
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"));
                action = "بازکردن مرورگر"; break;
            case "116":
                intent = new Intent(Intent.ACTION_DIAL); action = "بازکردن شماره‌گیر سیستم"; break;
            case "117":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR);
                action = "اجرای تقویم"; break;
            case "118":
                intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS); action = "بازکردن تنظیمات دسترسی‌پذیری"; break;
            case "119":
                intent = new Intent(Settings.ACTION_LOCALE_SETTINGS); action = "بازکردن تنظیمات زبان"; break;
            case "120":
                intent = new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS); action = "بازکردن تنظیمات حافظه"; break;
            case "121": {
                addHistory(code, "لرزش کوتاه گوشی");
                enteredNumber.setLength(0); refreshNumber();
                try {
                    Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                    if (vibrator != null && vibrator.hasVibrator()) {
                        if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createOneShot(260, VibrationEffect.DEFAULT_AMPLITUDE));
                        else vibrator.vibrate(260);
                    } else toast("این دستگاه موتور لرزش ندارد.");
                } catch (Exception e) { toast("اجرای لرزش ممکن نشد."); }
                return;
            }
            case "122": {
                addHistory(code, "پخش بوق کوتاه");
                enteredNumber.setLength(0); refreshNumber();
                try {
                    if (toneGenerator == null) toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
                    toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 260);
                } catch (Exception e) { toast("پخش صدا ممکن نشد."); }
                return;
            }
            case "123":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_FILES);
                action = "اجرای مدیریت فایل"; break;
            case "124":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY);
                action = "اجرای گالری"; break;
            case "125":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS);
                action = "اجرای برنامه مخاطبین"; break;
            case "126":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL);
                action = "اجرای برنامه ایمیل"; break;
            case "127":
                intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS);
                action = "اجرای برنامه نقشه"; break;
            default:
                toast("کد فرمان شناخته نشد.");
                return;
        }
        addHistory(code, action);
        enteredNumber.setLength(0);
        refreshNumber();
        try {
            startActivity(intent);
        } catch (Exception e) {
            toast("برنامه یا صفحه موردنظر در این دستگاه در دسترس نیست.");
        }
    }


    private void requestVoiceMicrophone() {
        if (voiceRoomClient == null) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                new AlertDialog.Builder(this)
                        .setTitle("اجازه میکروفون")
                        .setMessage("برای ارسال صدای شما، اجازه میکروفون لازم است. میکروفون فقط پس از روشن‌کردن آن فعال می‌شود.")
                        .setPositiveButton("ادامه", (d, w) -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_VOICE_MIC))
                        .setNegativeButton("انصراف", null)
                        .show();
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_VOICE_MIC);
            }
            return;
        }
        voiceRoomClient.setMicEnabled(true);
    }

    private void showVoicePermissionSettingsGuide() {
        new AlertDialog.Builder(this)
                .setTitle("اجازه میکروفون داده نشد")
                .setMessage("برای صحبت‌کردن، از تنظیمات گوشی وارد بخش برنامه‌ها، تلفن هوشمند، مجوزها و سپس میکروفون شوید و اجازه را فعال کنید. تا آن زمان می‌توانید در اتاق بمانید و صدای طرف مقابل را بشنوید.")
                .setPositiveButton("تنظیمات برنامه", (d, w) -> {
                    try {
                        Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception e) {
                        toast("تنظیمات برنامه در این دستگاه در دسترس نیست.");
                    }
                })
                .setNegativeButton("بعداً", null)
                .show();
    }

    private void showVoiceRoomMenu() {
        currentPage = "voice_menu";
        LinearLayout root = verticalRoot();
        addHeader(root, "مکالمه بی‌سیم");
        ScrollView sc = scroll(root);
        LinearLayout c = column(sc);
        addButton(c,"اتاق‌های دائمی و گروهی",true,this::openGroup);
        addGap(c,14);
        addText(c, "با یک نفر دیگر اتاق صوتی دو نفره بسازید. هر دو دستگاه به اینترنت نیاز دارند، اما لازم نیست در یک شبکه Wi-Fi باشند. کد 1395 را وارد کنید و دکمه اجرای فرمان را بزنید.", 13, muted(), false);
        addGap(c, 12);
        addButton(c, "ساخت اتاق جدید و دریافت کد", true, this::startVoiceRoomCreate);
        addButton(c, "ورود به اتاق با کد اتصال", false, this::showVoiceJoinScreen);
        addGap(c, 12);
        addText(c, "برای ساخت اتاق، نفر اول کد شش‌رقمی می‌گیرد. نفر دوم پس از واردکردن 1395، گزینه ورود را انتخاب می‌کند و همان کد را وارد می‌کند.", 11, muted(), false);
        addText(c, "مکالمه فقط بین دو دستگاه است. میکروفون تا زمانی که دکمه قرمز را فعال نکنید خاموش می‌ماند.", 11, muted(), false);
        setContentView(root);
    }

    private void initVoiceRoomClient() {
        gateHandler.removeCallbacks(monitorCall);gateHandler.post(monitorCall);
        final long generation=++voiceGeneration;
        if (voiceRoomClient != null) voiceRoomClient.leave();
        voiceRoomClient = new VoiceRoomClient(this, new VoiceRoomClient.Listener() {
            @Override public void onRoomCreated(String code) {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                activeVoiceCode = code;
                showVoiceWaitingScreen(code, "کد را برای نفر دوم بفرستید.");
            }
            @Override public void onRoomJoined() {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                showVoiceCallScreen("به اتاق متصل شدی؛ منتظر برقراری ارتباط صوتی...");
            }
            @Override public void onPeerReady() {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                showVoiceCallScreen("نفر دوم متصل شد؛ در حال برقراری تماس...");
            }
            @Override public void onCallConnected() {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                callChanged();showVoiceCallScreen("ارتباط صوتی برقرار است.");
            }
            @Override public void onStatus(String message) {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                if (voiceStatusView != null) voiceStatusView.setText(message);
            }
            @Override public void onMicChanged(boolean enabled) {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                updateVoiceMicUi(enabled);
            }
            @Override public void onError(String message) {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                if (voiceStatusView != null) voiceStatusView.setText(message);
                toast(message);
            }
            @Override public void onEnded() {
                if(generation!=voiceGeneration||isFinishing()||isDestroyed())return;
                voiceRoomClient = null;callChanged();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                voiceStatusView = null;
                voiceMicButton = null;
                voiceMicStatusView = null;
                showDialer();
                updateLockVisibility();
                toast("ارتباط مکالمه پایان یافت.");
            }
        });
    }

    private void startVoiceRoomCreate() {
        if(maintenanceActive||!voiceFeatureEnabled){toast("مکالمه صوتی موقتاً در دسترس نیست.");return;}
        initVoiceRoomClient();
        activeVoiceCode = "";
        showVoiceWaitingScreen("", "در حال ساخت اتاق و دریافت کد اتصال...");
        voiceRoomClient.createRoom();
    }

    private void showVoiceJoinScreen() {
        currentPage = "voice_join";
        LinearLayout root = verticalRoot();
        addHeader(root, "ورود به اتاق مکالمه");
        ScrollView sc = scroll(root);
        LinearLayout c = column(sc);
        addText(c, "کد شش‌رقمی را از سازنده اتاق دریافت کنید.", 13, muted(), false);
        voiceCodeInput = new EditText(this);
        voiceCodeInput.setSingleLine(true);
        voiceCodeInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        voiceCodeInput.setTextSize(25);
        voiceCodeInput.setTextColor(fg());
        voiceCodeInput.setHintTextColor(muted());
        voiceCodeInput.setHint("کد اتصال");
        voiceCodeInput.setGravity(Gravity.CENTER);
        voiceCodeInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        voiceCodeInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        voiceCodeInput.setBackground(rounded(surface2(), RED, 13));
        LinearLayout.LayoutParams inputP = new LinearLayout.LayoutParams(-1, dp(62));
        inputP.topMargin = dp(12);
        c.addView(voiceCodeInput, inputP);
        addButton(c, "اتصال به اتاق", true, () -> {
            String code = asciiDigits(voiceCodeInput.getText().toString()).replaceAll("\\s+", "");
            if (!code.matches("[0-9]{6}")) {
                toast("کد اتصال باید شش رقم باشد.");
                return;
            }
            activeVoiceCode = code;
            initVoiceRoomClient();
            showVoiceWaitingScreen("", "در حال اتصال به اتاق...");
            voiceRoomClient.joinRoom(code);
        });
        setContentView(root);
    }

    private void showVoiceWaitingScreen(String code, String status) {
        currentPage = "voice_waiting";
        LinearLayout root = verticalRoot();
        addHeader(root, "اتاق مکالمه");
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(12), dp(14), dp(12), dp(14));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        addText(content, "کد اتصال را فقط برای یک نفر ارسال کنید.", 13, muted(), false);
        if (code != null && !code.isEmpty()) {
            TextView codeView = text(displayDigits(code), 36, RED, true);
            codeView.setGravity(Gravity.CENTER);
            codeView.setTextDirection(View.TEXT_DIRECTION_LTR);
            codeView.setBackground(rounded(surface2(), RED, 18));
            LinearLayout.LayoutParams codeP = new LinearLayout.LayoutParams(-1, dp(92));
            codeP.topMargin = dp(14);
            codeP.bottomMargin = dp(14);
            content.addView(codeView, codeP);
            addButton(content, "کپی کد اتصال", false, () -> {
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("کد اتاق", code));
                    toast("کد اتصال کپی شد.");
                }
            });
        }
        voiceStatusView = text(status, 13, fg(), true);
        voiceStatusView.setGravity(Gravity.CENTER);
        voiceStatusView.setPadding(dp(6), dp(18), dp(6), dp(18));
        content.addView(voiceStatusView, new LinearLayout.LayoutParams(-1, -2));
        addText(content, "برای برقرارماندن اتصال، برنامه را تا شروع مکالمه باز نگه دارید.", 11, muted(), false);
        addButton(root, "لغو و بازگشت", false, this::confirmLeaveVoiceRoom);
        setContentView(root);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showVoiceCallScreen(String status) {
        currentPage = "voice_call";
        LinearLayout root = verticalRoot();
        addHeader(root, "مکالمه صوتی");
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        addText(content, "اتاق خصوصی · کد " + displayDigits(activeVoiceCode), 12, muted(), false);
        voiceStatusView = text(status, 14, fg(), true);
        voiceStatusView.setGravity(Gravity.CENTER);
        voiceStatusView.setPadding(dp(8), dp(16), dp(8), dp(16));
        content.addView(voiceStatusView, new LinearLayout.LayoutParams(-1, -2));
        voiceMicButton = text("🎙", 38, Color.WHITE, true);
        voiceMicButton.setGravity(Gravity.CENTER);
        voiceMicButton.setElevation(dp(8));
        LinearLayout.LayoutParams micP = new LinearLayout.LayoutParams(dp(124), dp(124));
        micP.topMargin = dp(16);
        micP.bottomMargin = dp(12);
        content.addView(voiceMicButton, micP);
        voiceMicButton.setOnClickListener(v -> {
            if (voiceRoomClient == null) return;
            if (voiceRoomClient.isMicEnabled()) voiceRoomClient.setMicEnabled(false);
            else requestVoiceMicrophone();
        });
        voiceMicStatusView = text("میکروفون خاموش است؛ برای صحبت دکمه قرمز را بزنید.", 12, muted(), false);
        voiceMicStatusView.setGravity(Gravity.CENTER);
        content.addView(voiceMicStatusView, new LinearLayout.LayoutParams(-1, -2));
        addButton(root, "پایان مکالمه", false, this::confirmLeaveVoiceRoom);
        updateVoiceMicUi(voiceRoomClient != null && voiceRoomClient.isMicEnabled());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(root);
    }

    private void updateVoiceMicUi(boolean enabled) {
        if (voiceMicButton != null) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(enabled ? Color.rgb(174, 24, 42) : RED);
            circle.setStroke(dp(enabled ? 5 : 2), enabled ? Color.rgb(255, 170, 180) : Color.rgb(115, 22, 34));
            voiceMicButton.setBackground(circle);
            voiceMicButton.setText("🎙");
        }
        if (voiceMicStatusView != null) {
            voiceMicStatusView.setText(enabled ? "میکروفون روشن است؛ صدای شما ارسال می‌شود." : "میکروفون خاموش است؛ برای صحبت دکمه قرمز را بزنید.");
            voiceMicStatusView.setTextColor(enabled ? RED : muted());
        }
    }

    private void confirmLeaveVoiceRoom() {
        new AlertDialog.Builder(this)
                .setTitle("پایان مکالمه")
                .setMessage("آیا می‌خواهید اتاق صوتی را ببندید و از مکالمه خارج شوید؟")
                .setPositiveButton("پایان مکالمه", (d, w) -> finishVoiceRoom())
                .setNegativeButton("ادامه مکالمه", null)
                .show();
    }

    private void finishVoiceRoom() {
        voiceGeneration++;
        if (voiceRoomClient != null) {
            voiceRoomClient.leave();
            voiceRoomClient = null;
        }
        callChanged();
        voiceStatusView = null;
        voiceMicButton = null;
        voiceMicStatusView = null;
        voiceCodeInput = null;
        activeVoiceCode = "";
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showDialer();
    }

    private void showWhatsNewDialog(int previousVersionCode) {
        String message = "ساعت ایران و تاریخ شمسی، فرمان‌های شخصی برنامه و فایل، قفل محلی و اتاق‌های گروهی از بخش ۱۳۹۵ اضافه شده‌اند. تماس دونفره همچنان در دسترس است.";
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("تغییرات نسخه " + BuildConfig.VERSION_NAME)
                .setMessage(message)
                .setPositiveButton("متوجه شدم", (d, w) -> {})
                .create();
        dialog.setCancelable(true);
        dialog.setOnDismissListener(d -> prefs.edit().putInt("last_seen_version_code", BuildConfig.VERSION_CODE).apply());
        dialog.show();
    }

    @Override protected void onDestroy() {
        gateHandler.removeCallbacksAndMessages(null);gate.close();
        if(group!=null){group.destroy();group=null;}
        if(foregroundAudio)stopService(new Intent(this,CallService.class));
        workers.close();
        downloadWorker.shutdown();
        voiceGeneration++;
        contactsGeneration++;
        if (voiceRoomClient != null) {
            voiceRoomClient.leave();
            voiceRoomClient = null;
        }
        if (toneGenerator != null) {
            try { toneGenerator.release(); } catch (Exception ignored) {}
            toneGenerator = null;
        }
        super.onDestroy();
    }

    private void showInfoScreen() {
        currentPage = "about";
        infoScreenVisible = true;
        LinearLayout root = verticalRoot();
        addHeader(root, "درباره برنامه");
        ScrollView sc = scroll(root);
        LinearLayout c = column(sc);
        addText(c, "تلفن هوشمند", 25, fg(), true);
        addText(c, "نسخه " + BuildConfig.VERSION_NAME + "  ·  کد " + BuildConfig.VERSION_CODE, 12, muted(), false);
        addGap(c, 12);
        addText(c, "سازنده", 12, muted(), false);
        creatorDisplay = text(creatorName.isEmpty() ? "در حال دریافت اطلاعات..." : creatorName, 19, fg(), true);
        c.addView(creatorDisplay, new LinearLayout.LayoutParams(-1, dp(48)));
        addText(c, appDescription, 14, fg(), false);
        addText(c, "امکانات این بخش در حال توسعه است و به‌زودی منتشر خواهد شد.", 13, muted(), false);
        addButton(c, "مشاهده اطلاعیه‌ها", false, this::showAnnouncementsScreen);
        setContentView(root);
    }

    private void showSettingsScreen() {
        currentPage = "settings";
        LinearLayout root = verticalRoot();
        addHeader(root, "تنظیمات");
        ScrollView sc = scroll(root);
        LinearLayout c = column(sc);
        addText(c, "ظاهر و تجربه کاربری", 16, fg(), true);
        addSwitch(c, "حالت روشن", "تغییر بین تم روشن و مشکی", "light_theme", false, v -> showSettingsScreen());
        addSwitch(c, "لرزش کلیدها", "بازخورد لمسی هنگام لمس اعداد", "vibration", true, v -> {});
        addSwitch(c, "صدای کلیدها", "پخش صدای کوتاه هنگام شماره‌گیری", "key_sound", false, v -> {});
        addSwitch(c, "دانلود بروزرسانی فقط با Wi-Fi", "برای کنترل مصرف اینترنت", "wifi_only", false, v -> {});
        addSwitch(c, "بررسی خودکار بروزرسانی", "بررسی نسخه جدید هنگام اجرای برنامه", "auto_updates", true, v -> {});
        addSwitch(c, "کانال آزمایشی Beta", "دریافت نسخه‌های آزمایشی در صورت انتشار", "beta_channel", false, v -> {});
        addButton(c,vault.enabled()?"تغییر یا حذف قفل برنامه":"پین، الگو یا گذرواژه برنامه",false,()->gate.configure(()->{
            appVerified=true;lockAuthenticated=true;updateLockVisibility();showSettingsScreen();
        }));
        addSwitch(c, "قفل با امنیت دستگاه", "استفاده از اثر انگشت، چهره یا PIN دستگاه", "biometric_lock", false, v -> {
            if (v) {
                KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                if (Build.VERSION.SDK_INT >= 23 && km != null && !km.isDeviceSecure()) {
                    prefs.edit().putBoolean("biometric_lock", false).apply();
                    toast("ابتدا قفل صفحه دستگاه را فعال کنید.");
                    showSettingsScreen();
                } else {
                    lockAuthenticated = false;
                    appVerified = !vault.enabled() || appVerified;
                    updateLockVisibility();
                    requireAccess();
                }
            } else {
                lockAuthenticated = !vault.enabled() || appVerified;
                updateLockVisibility();
                requireAccess();
            }
        });
        addSwitch(c, "نمایش اعلان‌ها", "نمایش اطلاعیه‌های منتشرشده در برنامه و نوار اعلان اندروید", "announcements_enabled", true, v -> {
            if (v && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            }
        });
        addGap(c, 12);
        addText(c, "اندازه کلیدهای شماره‌گیر", 15, fg(), true);
        SeekBar size = new SeekBar(this);
        size.setMax(24); size.setProgress(prefs.getInt("key_size",70)-58);
        c.addView(size, new LinearLayout.LayoutParams(-1, dp(42)));
        TextView sizeLabel = text(prefs.getInt("key_size",70)+" dp", 12, muted(), false);
        c.addView(sizeLabel);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int p,boolean user) { sizeLabel.setText((p+58)+" dp"); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { prefs.edit().putInt("key_size",s.getProgress()+58).apply(); toast("اندازه کلیدها ذخیره شد."); }
        });
        addButton(c, "تغییر نوع ارقام", false, () -> {
            int mode = (prefs.getInt("digit_style",0)+1)%3;
            prefs.edit().putInt("digit_style",mode).apply();
            toast(mode==0?"ارقام فارسی":mode==1?"ارقام عربی":"ارقام انگلیسی");
            showSettingsScreen();
        });
        addButton(c, "تغییر سبک پس‌زمینه", false, () -> {
            int mode=(prefs.getInt("background_style",0)+1)%3;
            prefs.edit().putInt("background_style",mode).apply();
            toast("سبک پس‌زمینه ذخیره شد.");
            showSettingsScreen();
        });
        addGap(c, 12);
        addText(c, "ارتباط و پشتیبانی", 16, fg(), true);
        addButton(c, "ارسال پیام به مدیر / مرکز پشتیبانی", true, this::showSupportScreen);
        addButton(c, "راه ارتباطی پشتیبانی", false, () -> {
            String email = prefs.getString("support_email", "");
            if (email.isEmpty()) toast("راه ارتباطی در سامانه ثبت نشده است.");
            else {
                Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(email)));
                try { startActivity(i); } catch (Exception e) { toast("برنامه ایمیل در دسترس نیست."); }
            }
        });
        addGap(c, 12);
        addText(c, "نگهداری برنامه", 16, fg(), true);
        addButton(c, "بررسی بروزرسانی برنامه", false, () -> checkForUpdates(true));
        addButton(c, "پشتیبان‌گیری از تنظیمات", false, this::createBackup);
        addButton(c, "بازیابی تنظیمات", false, this::chooseBackup);
        addButton(c, "اطلاعات برنامه و سازنده", false, this::showInfoScreen);
        addText(c, "برای انتخاب سیم‌کارت، برنامه تماس پیش‌فرض دستگاه باز می‌شود و انتخاب‌گر سیم‌کارت آن دستگاه را مدیریت می‌کند.", 11, muted(), false);
        setContentView(root);
    }
    private interface BooleanChangeListener { void accept(boolean checked); }

    private void addSwitch(LinearLayout box, String title, String subtitle, String key, boolean def, BooleanChangeListener changed) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setBackground(rounded(surface2(), 0, 12));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(title, 13, fg(), true));
        labels.addView(text(subtitle, 10, muted(), false));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setButtonTintList(null);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            changed.accept(checked);
        });
        row.addView(sw);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(6);
        box.addView(row, p);
    }

    private void openContacts() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS);
        } else showContactsScreen();
    }
    private void showContactsScreen() {
        currentPage = "contacts";
        final long generation=++contactsGeneration;
        contacts.clear();
        LinearLayout root = verticalRoot();
        addHeader(root, "مخاطبین");
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("جست‌وجوی نام یا شماره");
        search.setTextColor(fg()); search.setHintTextColor(muted()); search.setTypeface(vazir);
        search.setBackground(rounded(surface(), muted(), 12));
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));
        ScrollView sc = scroll(root);
        LinearLayout list = column(sc);
        addText(list,"در حال دریافت مخاطبین...",13,muted(),false);
        setContentView(root);
        runIo(()->{
        ArrayList<JSONObject> loaded=new ArrayList<>();
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        try (Cursor cursor = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
            if (cursor != null) while (cursor.moveToNext()) {
                String raw=cursor.getString(1);
                if(raw==null)continue;
                String number=asciiDigits(raw);
                String normalized=android.telephony.PhoneNumberUtils.normalizeNumber(number);
                if(normalized.isEmpty()||!seen.add(normalized))continue;
                JSONObject o = new JSONObject();
                o.put("name",cursor.getString(0)==null?"":cursor.getString(0));
                o.put("number",number);
                loaded.add(o);
            }
        } catch (Exception e) {
            postUi(()->{if(generation==contactsGeneration&&!isDestroyed()&&"contacts".equals(currentPage)){
                list.removeAllViews();addText(list,"خواندن مخاطبین انجام نشد.",13,muted(),false);
            }});
            return;
        }
        postUi(()->{
            if(generation!=contactsGeneration||isDestroyed()||isFinishing()||!"contacts".equals(currentPage))return;
            contacts.clear();contacts.addAll(loaded);
            renderContacts(list,search.getText().toString());
        });
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int st,int count,int after) {}
            public void onTextChanged(CharSequence s,int st,int before,int count) { renderContacts(list,s.toString()); }
            public void afterTextChanged(Editable e) {}
        });
    }
    private void renderContacts(LinearLayout list, String query) {
        renderContactsPage(list,query,0);
    }
    private void renderContactsPage(LinearLayout list, String query,int offset) {
        if(offset==0)list.removeAllViews();
        int matched=0;
        String q = query.toLowerCase(Locale.ROOT);
        int count=0;
        for (JSONObject o: contacts) {
            String name=o.optString("name",""), number=o.optString("number","");
            String numericQuery=asciiDigits(q).replaceAll("[^0-9+]","");
            if (!name.toLowerCase(Locale.ROOT).contains(q) && (numericQuery.isEmpty()||!android.telephony.PhoneNumberUtils.normalizeNumber(number).contains(numericQuery))) continue;
            if(matched++<offset)continue;
            if(count>=60){
                addButton(list,"نمایش مخاطبین بیشتر",false,()->{
                    list.removeViewAt(list.getChildCount()-1);
                    renderContactsPage(list,query,offset+60);
                });
                break;
            }
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10),dp(10),dp(10),dp(10)); row.setBackground(rounded(surface2(),0,12));
            LinearLayout labels=new LinearLayout(this); labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(name,14,fg(),true)); labels.addView(text(displayDigits(number),12,muted(),false));
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1f));
            TextView fav=actionButton("☆",false,()->toggleFavorite(name,number));
            fav.setTextSize(20); row.addView(fav,new LinearLayout.LayoutParams(dp(48),dp(42)));
            row.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(name)
                    .setItems(new String[]{"قرار دادن در شماره‌گیر","بازکردن برنامه تماس"},(d,w)->{
                        enteredNumber.setLength(0); enteredNumber.append(number);
                        if(w==0){showDialer();} else dialEnteredNumber();
                    }).show());
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(6); list.addView(row,p);
            count++;
        }
        if(count==0&&offset==0) addText(list,"مخاطبی پیدا نشد.",13,muted(),false);
    }
    private JSONArray favorites() {
        try { return new JSONArray(prefs.getString("favorites","[]")); } catch(Exception e){ return new JSONArray(); }
    }
    private void toggleFavorite(String name,String number) {
        JSONArray old=favorites(), next=new JSONArray(); boolean found=false;
        for(int i=0;i<old.length();i++){
            JSONObject o=old.optJSONObject(i);
            if(o!=null && number.equals(o.optString("number"))) found=true; else if(o!=null) next.put(o);
        }
        if(!found){JSONObject o=new JSONObject();try{o.put("name",name);o.put("number",number);next.put(o);}catch(Exception ignored){}}
        prefs.edit().putString("favorites",next.toString()).apply();
        toast(found?"از علاقه‌مندی‌ها حذف شد.":"به علاقه‌مندی‌ها افزوده شد.");
    }
    private void showFavoritesScreen() {
        currentPage="favorites";
        LinearLayout root=verticalRoot(); addHeader(root,"علاقه‌مندی‌ها");
        ScrollView sc=scroll(root); LinearLayout list=column(sc);
        JSONArray a=favorites();
        if(a.length()==0) addText(list,"هنوز مخاطبی به علاقه‌مندی‌ها اضافه نشده است.",13,muted(),false);
        for(int i=0;i<a.length();i++){
            JSONObject o=a.optJSONObject(i); if(o==null) continue;
            String name=o.optString("name",""), number=o.optString("number","");
            addButton(list,name+"  ·  "+displayDigits(number),false,()->{
                enteredNumber.setLength(0);enteredNumber.append(number);showDialer();
            });
            addButton(list,"حذف "+name,false,()->{toggleFavorite(name,number);showFavoritesScreen();});
        }
        setContentView(root);
    }
    private void showHistoryScreen() {
        currentPage="history";
        LinearLayout root=verticalRoot(); addHeader(root,"سوابق شماره‌گیری");
        ScrollView sc=scroll(root); LinearLayout list=column(sc);
        try{
            JSONArray a=new JSONArray(prefs.getString("history","[]"));
            if(a.length()==0)addText(list,"هنوز شماره‌ای از برنامه باز نشده است.",13,muted(),false);
            for(int i=0;i<a.length();i++){
                JSONObject o=a.optJSONObject(i); if(o==null)continue;
                String value=o.optString("value",""), action=o.optString("action","");
                addButton(list,displayDigits(value)+"  ·  "+action,false,()->{enteredNumber.setLength(0);enteredNumber.append(value);showDialer();});
            }
        }catch(Exception ignored){}
        addButton(list,"پاک‌کردن سوابق",false,()->new AlertDialog.Builder(this).setMessage("سوابق شماره‌گیری پاک شود؟").setPositiveButton("پاک شود",(d,w)->{prefs.edit().remove("history").apply();showHistoryScreen();}).setNegativeButton("انصراف",null).show());
        addText(list,"این فهرست فقط شماره‌هایی را نگه می‌دارد که از داخل این برنامه وارد یا به برنامه تماس منتقل شده‌اند؛ گزارش کامل تماس‌های سیستم نیست.",10,muted(),false);
        setContentView(root);
    }

    private void showSupportScreen() {
        currentPage="support";
        supportGeneration++;
        LinearLayout root=verticalRoot(); addHeader(root,"مرکز پشتیبانی");
        ScrollView sc=scroll(root); LinearLayout c=column(sc);
        if (maintenanceActive || !prefs.getBoolean("support_enabled", true)) {
            addText(c,"مرکز پشتیبانی موقتاً غیرفعال است.",17,fg(),true);
            addText(c,"در صورت نیاز، بعداً دوباره مراجعه کنید یا از راه ارتباطی ثبت‌شده در تنظیمات استفاده کنید.",12,muted(),false);
            setContentView(root);
            return;
        }
        addText(c,"پیام مستقیم به مدیر",18,fg(),true);
        addText(c,"پیام شما به‌صورت خصوصی در سامانه ثبت می‌شود و پاسخ مدیر در همین بخش نمایش داده خواهد شد.",11,muted(),false);
        EditText subject=new EditText(this); subject.setSingleLine(true); subject.setHint("موضوع درخواست"); subject.setTypeface(vazir); subject.setTextColor(fg()); subject.setHintTextColor(muted()); subject.setBackground(rounded(surface(),muted(),12)); subject.setPadding(dp(12),dp(8),dp(12),dp(8));
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(48));sp.topMargin=dp(8);c.addView(subject,sp);
        EditText message=new EditText(this); message.setHint("متن پیام خود را بنویسید..."); message.setTypeface(vazir); message.setTextColor(fg()); message.setHintTextColor(muted()); message.setGravity(Gravity.TOP|Gravity.RIGHT); message.setMinLines(3); message.setPadding(dp(12),dp(10),dp(12),dp(10)); message.setBackground(rounded(surface(),muted(),12));
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(-1,dp(118));mp.topMargin=dp(8);c.addView(message,mp);
        addButton(c,"ارسال پیام به مدیر",true,()->createSupportTicket(subject.getText().toString(),message.getText().toString()));
        addGap(c,12); addText(c,"درخواست‌های قبلی",16,fg(),true);
        TextView status=text("در حال دریافت پیام‌ها...",11,muted(),false);c.addView(status);
        LinearLayout tickets=new LinearLayout(this);tickets.setOrientation(LinearLayout.VERTICAL);c.addView(tickets);
        addButton(c,"بروزرسانی فهرست پیام‌ها",false,()->loadSupportTickets(tickets,status));
        setContentView(root);
        loadSupportTickets(tickets,status);
    }
    private JSONObject supportPayload(String action) throws Exception {
        JSONObject o=new JSONObject();o.put("action",action);o.put("installation_id",installId);o.put("access_token",supportToken);return o;
    }
    private JSONObject postJson(String endpoint, JSONObject body) throws Exception {
        return api.post(endpoint,body);
    }
    private void createSupportTicket(String subject,String message) {
        if(subject.trim().isEmpty()||message.trim().isEmpty()||subject.trim().length()>120||message.trim().length()>4000){toast("موضوع و متن پیام را کامل و در محدوده مجاز وارد کنید.");return;}
        runIo(()->{
            try{
                JSONObject p=supportPayload("create");p.put("subject",subject.trim());p.put("message",message.trim());
                JSONObject result=postJson(SUPPORT_FUNCTION,p);
                postUi(()->{toast("پیام شما برای مدیر ارسال شد.");showSupportScreen();});
            }catch(Exception e){postUi(()->toast("ارسال پیام انجام نشد: "+e.getMessage()));}
        });
    }
    private void loadSupportTickets(LinearLayout list,TextView status) {
        loadSupportTicketPage(list,status,0,++supportGeneration);
    }
    private void loadSupportTicketPage(LinearLayout list,TextView status,int offset,long generation) {
        runIo(()->{
            try{
                JSONObject p=supportPayload("list");p.put("offset",offset);p.put("limit",25);p.put("include_messages",false);
                JSONObject result=postJson(SUPPORT_FUNCTION,p);
                JSONArray rows=result.optJSONArray("tickets"); if(rows==null)rows=new JSONArray();
                JSONArray finalRows=rows;
                postUi(()->{
                    if(generation!=supportGeneration||isDestroyed()||!"support".equals(currentPage))return;
                    if(offset==0)list.removeAllViews();status.setText((offset+finalRows.length())+" درخواست نمایش داده شده");
                    if(finalRows.length()==0)addText(list,"هنوز درخواستی ثبت نکرده‌اید.",12,muted(),false);
                    for(int i=0;i<finalRows.length();i++){
                        JSONObject t=finalRows.optJSONObject(i);if(t==null)continue;
                        String id=t.optString("id"), title=t.optString("subject"), state=t.optString("status");
                        addButton(list,title+"  ·  "+supportStatus(state),false,()->showSupportConversation(id,title));
                    }
                    if(result.optBoolean("has_more",false))addButton(list,"درخواست‌های بیشتر",false,()->{
                        list.removeViewAt(list.getChildCount()-1);
                        loadSupportTicketPage(list,status,offset+finalRows.length(),generation);
                    });
                });
            }catch(Exception e){postUi(()->status.setText("دریافت پیام‌ها ناموفق بود. اتصال اینترنت را بررسی کنید."));}
        });
    }
    private String supportStatus(String s){if("answered".equals(s))return "پاسخ داده شده";if("in_progress".equals(s))return "در حال بررسی";if("closed".equals(s))return "بسته شده";return "در انتظار پاسخ";}
    private void showSupportConversation(String ticketId,String title) {
        showSupportConversationPage(ticketId,title,0);
    }
    private void showSupportConversationPage(String ticketId,String title,int offset) {
        final long generation=++supportGeneration;
        final String page=currentPage;
        runIo(()->{
            try{
                JSONObject selected;
                try{
                    JSONObject p=supportPayload("messages");p.put("ticket_id",ticketId);p.put("offset",offset);p.put("limit",50);
                    selected=postJson(SUPPORT_FUNCTION,p).optJSONObject("ticket");
                }catch(IllegalStateException e){
                    if(!"unknown_action".equals(e.getMessage())||offset!=0)throw e;
                    JSONObject result=postJson(SUPPORT_FUNCTION,supportPayload("list"));
                    JSONArray rows=result.optJSONArray("tickets");selected=null;
                    if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject t=rows.optJSONObject(i);if(t!=null&&ticketId.equals(t.optString("id"))){selected=t;break;}}
                }
                final JSONObject ticket=selected;
                postUi(()->{
                    if(generation!=supportGeneration||isDestroyed()||!page.equals(currentPage))return;
                    renderSupportConversation(ticketId,title,ticket,offset);
                });
            }catch(Exception e){postUi(()->{if(generation==supportGeneration&&!isDestroyed())toast("گفت‌وگو دریافت نشد.");});}
        });
    }
    private void renderSupportConversation(String ticketId,String title,JSONObject ticket,int offset) {
        if(ticket==null){toast("درخواست پیدا نشد.");return;}
        currentPage="support_thread";
        LinearLayout root=verticalRoot();addHeader(root,title);
        ScrollView sc=scroll(root);LinearLayout c=column(sc);
        if(ticket.optBoolean("has_more",false))addButton(c,"پیام‌های قدیمی‌تر",false,()->showSupportConversationPage(ticketId,title,offset+50));
        if(offset>0)addButton(c,"پیام‌های جدیدتر",false,()->showSupportConversationPage(ticketId,title,Math.max(0,offset-50)));
        JSONArray messages=ticket.optJSONArray("messages");
        if(messages!=null)for(int i=0;i<messages.length();i++){
            JSONObject m=messages.optJSONObject(i);if(m==null)continue;
            String who="admin".equals(m.optString("sender_role"))?"پاسخ مدیر":"پیام شما";
            LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(9),dp(12),dp(9));card.setBackground(rounded(surface2(),0,12));
            card.addView(text(who,11,RED,true));card.addView(text(m.optString("message",""),13,fg(),false));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(6);c.addView(card,p);
        }
        if("closed".equals(ticket.optString("status"))) {
            addText(c,"این درخواست بسته شده است و امکان ارسال پیام جدید ندارد.",11,muted(),false);
        } else {
            EditText reply=new EditText(this);reply.setHint("پاسخ شما...");reply.setTypeface(vazir);reply.setTextColor(fg());reply.setHintTextColor(muted());reply.setMinLines(2);reply.setGravity(Gravity.TOP|Gravity.RIGHT);reply.setBackground(rounded(surface(),muted(),12));reply.setPadding(dp(12),dp(10),dp(12),dp(10));
            c.addView(reply,new LinearLayout.LayoutParams(-1,dp(90)));
            addButton(c,"ارسال پاسخ",true,()->sendSupportReply(ticketId,reply.getText().toString()));
            addButton(c,"بستن این درخواست",false,()->closeSupportTicket(ticketId));
        }
        setContentView(root);
    }
    private void sendSupportReply(String ticketId,String message) {
        if(message.trim().isEmpty()||message.trim().length()>4000){toast("متن پاسخ را در محدوده مجاز وارد کنید.");return;}
        runIo(()->{
            try{JSONObject p=supportPayload("reply");p.put("ticket_id",ticketId);p.put("message",message.trim());postJson(SUPPORT_FUNCTION,p);postUi(()->showSupportConversation(ticketId,"گفت‌وگو با پشتیبانی"));}
            catch(Exception e){postUi(()->toast("ارسال پاسخ ناموفق بود: "+e.getMessage()));}
        });
    }
    private void closeSupportTicket(String ticketId) {
        new AlertDialog.Builder(this).setTitle("بستن درخواست").setMessage("این گفت‌وگو بسته شود؟ پس از بستن، امکان ارسال پاسخ جدید وجود نخواهد داشت.")
            .setPositiveButton("بستن درخواست",(d,w)->runIo(()->{
                try{JSONObject p=supportPayload("close");p.put("ticket_id",ticketId);postJson(SUPPORT_FUNCTION,p);postUi(()->{toast("درخواست بسته شد.");showSupportScreen();});}
                catch(Exception e){postUi(()->toast("بستن درخواست ناموفق بود: "+e.getMessage()));}
            })).setNegativeButton("انصراف",null).show();
    }

    private void showAnnouncementsScreen() {
        currentPage="announcements";
        LinearLayout root=verticalRoot();addHeader(root,"اعلان‌ها");
        ScrollView sc=scroll(root);LinearLayout c=column(sc);
        addText(c,"اطلاعیه‌های رسمی تلفن هوشمند",16,fg(),true);
        setContentView(root);
        runIo(()->{
            try{
                JSONArray rows=requestJsonArray(SUPABASE_URL+"/rest/v1/th_app_announcements?select=id,title,body,published_at,target_channel,min_version_code,max_version_code&is_published=eq.true&order=published_at.desc&limit=30");
                postUi(()->{
                    c.removeAllViews();
                    int shown=0;
                    for(int i=0;i<rows.length();i++){
                        JSONObject o=rows.optJSONObject(i);if(o==null)continue;
                        String channel=o.optString("target_channel","all");
                        if(!"all".equals(channel)&&!("beta".equals(channel)&&prefs.getBoolean("beta_channel",false))&&!("stable".equals(channel)&&!prefs.getBoolean("beta_channel",false)))continue;
                        if(BuildConfig.VERSION_CODE<o.optInt("min_version_code",1))continue;
                        int max=o.optInt("max_version_code",0);if(max>0&&BuildConfig.VERSION_CODE>max)continue;
                        shown++;
                        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(rounded(surface2(),0,12));
                        card.addView(text(o.optString("title"),15,fg(),true));
                        card.addView(text(o.optString("body"),12,muted(),false));
                        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(7);c.addView(card,p);
                    }
                    if(shown==0)addText(c,"اطلاعیه‌ای برای نسخه و کانال فعلی منتشر نشده است.",12,muted(),false);
                });
            }catch(Exception e){postUi(()->addText(c,"دریافت اطلاعیه‌ها ناموفق بود.",12,muted(),false));}
        });
    }

    private void createBackup() {
        new AlertDialog.Builder(this).setTitle("پشتیبان‌گیری")
            .setMessage("فایل پشتیبان می‌تواند شامل مخاطبین منتخب و تاریخچه شماره‌گیری باشد. آن را فقط در محل امن ذخیره کنید.")
            .setPositiveButton("ادامه",(d,w)->writeBackup()).setNegativeButton("لغو",null).show();
    }

    private void writeBackup() {
        runIo(()->{
            try{
                JSONObject backup=BackupStore.exportSettings(prefs);
                File base=getExternalFilesDir(null);
                if(base==null)throw new IllegalStateException("storage unavailable");
                File dir=new File(base,"backups");
                if(!dir.exists()&&!dir.mkdirs())throw new IllegalStateException("storage unavailable");
                File file=new File(dir,"telefon-hooshmand-settings.json");
                try(FileOutputStream out=new FileOutputStream(file)){out.write(backup.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
                Uri uri=FileProvider.getUriForFile(this,getPackageName()+".fileprovider",file);
                postUi(()->{
                    if(isLockEnabled()&&!lockAuthenticated)return;
                    Intent share=new Intent(Intent.ACTION_SEND);share.setType("application/json");share.putExtra(Intent.EXTRA_STREAM,uri);share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share,"پشتیبان‌گیری از تنظیمات"));
                });
            }catch(Exception e){postUi(()->toast("تهیه نسخه پشتیبان ناموفق بود."));}
        });
    }
    private void chooseBackup() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("application/json");i.addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i,REQUEST_RESTORE);}catch(Exception e){toast("انتخاب فایل پشتیبان ممکن نیست.");}
    }
    private void restoreBackup(Uri uri) {
        runIo(()->{
            try{
                BackupStore.restore(prefs,getContentResolver().openInputStream(uri));
                postUi(()->{toast("تنظیمات بازیابی شد.");if(!isLockEnabled()||lockAuthenticated)showSettingsScreen();});
            }catch(Exception e){postUi(()->toast("فایل پشتیبان معتبر نیست."));}
        });
    }
    private void showDeviceLock() {
        if (lockPromptShown || !prefs.getBoolean("biometric_lock",false)) return;
        KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        try {
            Intent i = km != null && km.isDeviceSecure()
                    ? km.createConfirmDeviceCredentialIntent("قفل تلفن هوشمند","برای ورود، هویت خود را تأیید کنید.") : null;
            if (i == null) throw new IllegalStateException("Device credential unavailable");
            lockPromptShown = true;awaitingDevice=true;
            startActivityForResult(i, REQUEST_DEVICE_LOCK);
        } catch (RuntimeException e) {
            lockPromptShown = false;awaitingDevice=false;
            lockAuthenticated = false;
            updateLockVisibility();
            toast("احراز هویت امن دستگاه در دسترس نیست. قفل صفحه را در تنظیمات اندروید فعال کنید.");
            finish();
        }
    }

    private void loadRemoteSettings() {
        runIo(()->{
            try{
                JSONArray rows=requestJsonArray(SUPABASE_URL+"/rest/v1/th_app_settings?select=creator_first_name,creator_last_name,app_description,support_email,maintenance_mode,maintenance_message,support_enabled,feature_flags&id=eq.1");
                if(rows.length()>0){
                    JSONObject o=rows.getJSONObject(0);
                    String first=o.optString("creator_first_name","").trim(),last=o.optString("creator_last_name","").trim();
                    creatorName=(first+" "+last).trim();appDescription=o.optString("app_description",appDescription);
                    supportEnabled=o.optBoolean("support_enabled",true);
                    prefs.edit().putString("support_email",o.optString("support_email",""))
                        .putBoolean("support_enabled",supportEnabled).apply();
                    final boolean maintenance=o.optBoolean("maintenance_mode",false);
                    final JSONObject flags=o.optJSONObject("feature_flags");
                    final String m=o.optString("maintenance_message","برنامه موقتاً در حال بروزرسانی است.");
                    postUi(()->{
                        if(isFinishing()||isDestroyed())return;
                        if(creatorDisplay!=null&&infoScreenVisible)creatorDisplay.setText(creatorName.isEmpty()?"نام سازنده ثبت نشده است":creatorName);
                        boolean newlyActive=maintenance&&!maintenanceActive;
                        maintenanceActive=maintenance;
                        voiceFeatureEnabled=flags==null||flags.optBoolean("voice_enabled",true);
                        shortcutFeatureEnabled=flags==null||flags.optBoolean("shortcuts_enabled",true);
                        if(newlyActive&&(!isLockEnabled()||lockAuthenticated))
                            new AlertDialog.Builder(this).setTitle("اطلاعیه سامانه").setMessage(m).setPositiveButton("متوجه شدم",null).show();
                    });
                }
            }catch(Exception ignored){}
        });
    }
    private void loadShortcuts() {
        runIo(()->{
            try{
                JSONArray rows=loadReservedShortcuts(false);
                postUi(() -> rememberRemoteReservations(rows));
            }catch(Exception ignored){}
        });
    }
    private void loadAnnouncements() {
        if(!prefs.getBoolean("announcements_enabled",true))return;
        runIo(()->{
            try{
                JSONArray rows=requestJsonArray(SUPABASE_URL+"/rest/v1/th_app_announcements?select=id,title,body,target_channel,min_version_code,max_version_code&is_published=eq.true&order=published_at.desc&limit=20");
                String seen=prefs.getString("seen_announcements","");
                for(int i=0;i<rows.length();i++){
                    JSONObject o=rows.optJSONObject(i);if(o==null)continue;
                    String channel=o.optString("target_channel","all");
                    if(!"all".equals(channel)&&!("beta".equals(channel)&&prefs.getBoolean("beta_channel",false))&&!("stable".equals(channel)&&!prefs.getBoolean("beta_channel",false)))continue;
                    if(BuildConfig.VERSION_CODE<o.optInt("min_version_code",1))continue;
                    int max=o.optInt("max_version_code",0);if(max>0&&BuildConfig.VERSION_CODE>max)continue;
                    String id=o.optString("id");if(id.isEmpty()||java.util.Arrays.asList(seen.split("\\|")).contains(id))continue;
                    String title=o.optString("title"),body=o.optString("body");
                    postUi(()->{
                        if(isFinishing()||isDestroyed()||!prefs.getBoolean("announcements_enabled",true)||(isLockEnabled()&&!lockAuthenticated))return;
                        String currentSeen=prefs.getString("seen_announcements","");
                        java.util.LinkedHashSet<String> ids=new java.util.LinkedHashSet<>(java.util.Arrays.asList(currentSeen.split("\\|")));
                        ids.remove("");
                        if(ids.contains(id))return;
                        new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("متوجه شدم",null).show();
                        postAnnouncementNotification(title,body);
                        ids.add(id);
                        while(ids.size()>500)ids.remove(ids.iterator().next());
                        prefs.edit().putString("seen_announcements",android.text.TextUtils.join("|",ids)).apply();
                    });
                    break;
                }
            }catch(Exception ignored){}
        });
    }

    private void postAnnouncementNotification(String title,String body) {
        if(!prefs.getBoolean("announcements_enabled",true))return;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(manager==null)return;
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel channel=new NotificationChannel(ANNOUNCEMENT_CHANNEL,"اطلاعیه‌های تلفن هوشمند",NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("اطلاعیه‌های رسمی و تغییرات برنامه تلفن هوشمند");
            manager.createNotificationChannel(channel);
        }
        Intent open=new Intent(this,MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending=PendingIntent.getActivity(this,5201,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder=Build.VERSION.SDK_INT>=26
            ? new Notification.Builder(this,ANNOUNCEMENT_CHANNEL)
            : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentText(body)
            .setStyle(new Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE);
        manager.notify(Math.abs((title+"|"+body).hashCode()),builder.build());
    }

    private void checkForUpdates(boolean manual) {
        if(prefs.getBoolean("wifi_only",false)&&!isWifiConnected()){
            if(manual)toast("برای بررسی بروزرسانی، به Wi-Fi متصل شوید.");
            return;
        }
        runIo(()->{
            try{
                String channel=prefs.getBoolean("beta_channel",false)?"beta":"stable";
                JSONArray rows=requestJsonArray(SUPABASE_URL+"/rest/v1/th_app_releases?select=version_name,version_code,release_notes,update_policy,apk_object_path,min_supported_version_code,rollout_percent,channel,apk_sha256&is_published=eq.true&order=version_code.desc&limit=30");
                ArrayList<ReleasePolicy.Candidate<JSONObject>> candidates=new ArrayList<>();
                for(int i=0;i<rows.length();i++){
                    JSONObject r=rows.optJSONObject(i);if(r==null)continue;
                    candidates.add(new ReleasePolicy.Candidate<>(r,r.optString("channel","stable"),r.optInt("version_code",0),r.optInt("min_supported_version_code",1),r.optInt("rollout_percent",100)));
                }
                JSONObject candidate=ReleasePolicy.choose(candidates,"beta".equals(channel),BuildConfig.VERSION_CODE,ReleasePolicy.bucket(installId));
                if(candidate==null){if(manual)postUi(()->toast("برنامه شما آخرین نسخه را دارد."));return;}
                JSONObject selected=candidate;
                recordTelemetry("update_available",BuildConfig.VERSION_CODE,selected.optInt("version_code"),null);
                postUi(()->showUpdateDialog(selected));
            }catch(Exception e){if(manual)postUi(()->toast("بررسی بروزرسانی انجام نشد. اتصال اینترنت را بررسی کنید."));}
        });
    }
    private boolean isWifiConnected() {
        try{
            ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            if(cm==null)return false;
            Network n=cm.getActiveNetwork();if(n==null)return false;
            NetworkCapabilities c=cm.getNetworkCapabilities(n);
            return c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        }catch(Exception e){return false;}
    }
    private void showUpdateDialog(JSONObject release) {
        if(isFinishing()||isDestroyed()||updateDialogShown||(isLockEnabled()&&!lockAuthenticated))return;
        updateDialogShown=true;
        String version=release.optString("version_name","نسخه جدید");
        String notes=release.optString("release_notes","");
        boolean mandatory="mandatory".equalsIgnoreCase(release.optString("update_policy","optional"))
                || BuildConfig.VERSION_CODE<release.optInt("min_supported_version_code",1);
        String msg="نسخه "+version+" منتشر شده است.";
        if(!notes.trim().isEmpty())msg+="\n\n"+notes;
        msg+="\n\nپس از دانلود و بررسی فایل، نصب نهایی فقط در پنجره رسمی اندروید و با تأیید شما انجام می‌شود.";
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(mandatory?"بروزرسانی ضروری":"بروزرسانی جدید").setMessage(msg)
                .setPositiveButton("دانلود و نصب",(d,w)->downloadAndInstall(release));
        if(!mandatory)b.setNegativeButton("بعداً",(d,w)->updateDialogShown=false);
        AlertDialog dialog=b.create();dialog.setCancelable(!mandatory);dialog.setCanceledOnTouchOutside(!mandatory);dialog.setOnCancelListener(d -> updateDialogShown=false);dialog.show();
    }
    private void downloadAndInstall(JSONObject release) {
        if(prefs.getBoolean("wifi_only",false)&&!isWifiConnected()){toast("دانلود فقط از طریق Wi-Fi فعال است.");updateDialogShown=false;return;}
        String objectPath=release.optString("apk_object_path","");
        if(objectPath.isEmpty()){toast("مسیر فایل بروزرسانی معتبر نیست.");updateDialogShown=false;return;}
        final String expectedHash=release.optString("apk_sha256","").toLowerCase(Locale.ROOT);
        if(!ReleasePolicy.validSha256(expectedHash)){toast("هش معتبر نسخه موجود نیست.");updateDialogShown=false;return;}
        if(!DOWNLOAD_ACTIVE.compareAndSet(false,true)){toast("دانلود دیگری در حال اجرا است.");updateDialogShown=false;return;}
        recordTelemetry("download_started",BuildConfig.VERSION_CODE,release.optInt("version_code"),null);
        ProgressDialog progress=new ProgressDialog(this);progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMessage("در حال دریافت بروزرسانی...");progress.setMax(100);progress.setCancelable(false);progress.show();
        downloadWorker.execute(()->{
            File target=null;Exception failure=null;
            try{
                StringBuilder encoded=new StringBuilder();for(String part:objectPath.split("/")){if(encoded.length()>0)encoded.append("/");encoded.append(Uri.encode(part));}
                URL url=new URL(SUPABASE_URL+"/storage/v1/object/public/"+APK_BUCKET+"/"+encoded);
                File dir=new File(getExternalFilesDir(null),"updates");if(!dir.exists()&&!dir.mkdirs())throw new IllegalStateException("ساخت پوشه بروزرسانی ناموفق بود.");
                File part=new File(dir,"telefon-hooshmand-update.apk.part");
                String identity=objectPath+"|"+expectedHash;
                if(!identity.equals(prefs.getString("update_part_path",""))){
                    if(part.exists()&&!part.delete())throw new IllegalStateException("پاکسازی فایل قبلی ممکن نیست.");
                    prefs.edit().putString("update_part_path",identity).apply();
                }
                long existing=part.exists()?part.length():0;
                if(existing>MAX_APK_BYTES){if(!part.delete())throw new IllegalStateException("فایل ناقص نامعتبر");existing=0;}
                boolean complete=existing>=1024&&expectedHash.equals(fileSha256(part));
                if(!complete){
                    HttpURLConnection c=null;
                    try{
                        boolean wifiOnly=prefs.getBoolean("wifi_only",false);
                        if(wifiOnly){
                            ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
                            Network network=cm==null?null:cm.getActiveNetwork();
                            NetworkCapabilities caps=network==null?null:cm.getNetworkCapabilities(network);
                            if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))throw new IllegalStateException("اتصال Wi-Fi قطع است.");
                            c=(HttpURLConnection)network.openConnection(url);
                        }else c=(HttpURLConnection)url.openConnection();
                        c.setConnectTimeout(20000);c.setReadTimeout(30000);
                        c.setInstanceFollowRedirects(false);
                        c.setRequestProperty("Accept-Encoding","identity");
                        if(existing>0)c.setRequestProperty("Range","bytes="+existing+"-");
                        int status=c.getResponseCode();
                        if(status==416){part.delete();throw new IllegalStateException("فایل ناقص پاک شد؛ دوباره تلاش کنید.");}
                        if(status!=200&&status!=206)throw new IllegalStateException("HTTP "+status);
                        boolean append=status==206;
                        long total=-1;
                        if(append){
                            String header=c.getHeaderField("Content-Range");
                            java.util.regex.Matcher m=java.util.regex.Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(header==null?"":header);
                            if(!m.matches()||Long.parseLong(m.group(1))!=existing||Long.parseLong(m.group(2))!=Long.parseLong(m.group(3))-1){
                                part.delete();throw new IllegalStateException("پاسخ ادامه دانلود نامعتبر است؛ دوباره تلاش کنید.");
                            }
                            total=Long.parseLong(m.group(3));
                        }else{
                            existing=0;
                            String header=c.getHeaderField("Content-Length");
                            if(header!=null)total=Long.parseLong(header);
                        }
                        if(total>MAX_APK_BYTES||total==0||dir.getUsableSpace()<((total<0?MAX_APK_BYTES:total)-existing))
                            throw new IllegalStateException("اندازه فایل یا فضای حافظه مناسب نیست.");
                        try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(part,append)){
                            byte[] buf=new byte[16384];int n;long done=existing;
                            while((n=in.read(buf))!=-1){
                                if(isDestroyed()||isFinishing())throw new IllegalStateException("دانلود متوقف شد.");
                                if(prefs.getBoolean("wifi_only",false)&&(!wifiOnly||!isWifiConnected()))throw new IllegalStateException("اتصال Wi-Fi تغییر کرد.");
                                if(done+n>MAX_APK_BYTES||(total>=0&&done+n>total))throw new IllegalStateException("اندازه فایل نامعتبر است.");
                                out.write(buf,0,n);done+=n;
                                if(total>0){int pct=(int)(done*100/total);postUi(()->{if(!isDestroyed())progress.setProgress(pct);});}
                            }
                            out.flush();
                            if(total>=0&&done!=total)throw new IllegalStateException("دانلود ناقص است.");
                        }
                    }finally{if(c!=null)c.disconnect();}
                }
                if(part.length()<1024||!expectedHash.equals(fileSha256(part))){
                    part.delete();throw new IllegalStateException("صحت فایل بروزرسانی تأیید نشد.");
                }
                verifyApk(part,release.optInt("version_code",0));
                target=new File(dir,"telefon-hooshmand-update.apk");
                if(target.exists()&&!target.delete())throw new IllegalStateException("پاکسازی فایل قبلی ممکن نیست.");
                if(!part.renameTo(target))throw new IllegalStateException("ذخیره فایل بروزرسانی ناموفق بود.");
                prefs.edit().remove("update_part_path").apply();
                verifyApk(target,release.optInt("version_code",0));
            }catch(Exception e){failure=e;if(target!=null)target.delete();}
            finally{DOWNLOAD_ACTIVE.set(false);}
            File downloaded=target;Exception error=failure;
            postUi(()->{
                if(isDestroyed()||isFinishing())return;
                if(progress.isShowing())progress.dismiss();
                if(error!=null||downloaded==null){updateDialogShown=false;recordTelemetry("update_failed",BuildConfig.VERSION_CODE,release.optInt("version_code"),error==null?null:error.getClass().getSimpleName());toast("دریافت یا بررسی فایل بروزرسانی ناموفق بود: "+(error==null?"خطای نامشخص":error.getMessage()));return;}
                recordTelemetry("download_completed",BuildConfig.VERSION_CODE,release.optInt("version_code"),null);
                pendingUpdateFile=downloaded;
                if(!canInstallPackages()){
                    showInstallPermissionGuide();
                }else{pendingUpdateFile=null;installApk(downloaded);}
            });
        });
    }
    private void verifyApk(File file,int expectedVersion) throws Exception {
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo archive=getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),flags);
        if(archive==null||!getPackageName().equals(archive.packageName))throw new IllegalStateException("فایل متعلق به برنامه تلفن هوشمند نیست.");
        long version=Build.VERSION.SDK_INT>=28?archive.getLongVersionCode():archive.versionCode;
        if(expectedVersion<=BuildConfig.VERSION_CODE||version!=expectedVersion)throw new IllegalStateException("شماره نسخه فایل با اطلاعات سامانه مطابقت ندارد یا قدیمی است.");
        PackageInfo installed=getPackageManager().getPackageInfo(getPackageName(),flags);
        Signature[] a=signatures(archive),b=signatures(installed);
        if(a.length==0||b.length==0||!new java.util.HashSet<>(java.util.Arrays.asList(a)).equals(new java.util.HashSet<>(java.util.Arrays.asList(b))))
            throw new IllegalStateException("امضای APK با نسخه نصب‌شده یکسان نیست.");
    }
    private Signature[] signatures(PackageInfo info) {
        if(Build.VERSION.SDK_INT>=28&&info.signingInfo!=null)return info.signingInfo.getApkContentsSigners();
        return info.signatures==null?new Signature[0]:info.signatures;
    }
    private String fileSha256(File file) throws Exception {
        return FileIntegrity.sha256(file);
    }
    private boolean canInstallPackages(){return Build.VERSION.SDK_INT<26||getPackageManager().canRequestPackageInstalls();}
    private void showInstallPermissionGuide() {
        if (pendingUpdateFile == null || installPermissionDialogVisible) return;
        installPermissionDialogVisible = true;
        new AlertDialog.Builder(this)
                .setTitle("اجازه نصب بروزرسانی")
                .setMessage("فایل بروزرسانی دانلود و صحت آن بررسی شده است. برای ادامه، اجازه «نصب برنامه‌های ناشناس» را فقط برای تلفن هوشمند فعال کنید. نصب نهایی همچنان در پنجره رسمی اندروید و با تأیید شما انجام می‌شود.")
                .setPositiveButton("بازکردن تنظیمات", (d, w) -> {
                    installPermissionDialogVisible = false;
                    try {
                        if (Build.VERSION.SDK_INT >= 26) {
                            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                            startActivityForResult(settings, REQUEST_INSTALL_PERMISSION);
                        } else {
                            File f = pendingUpdateFile; pendingUpdateFile = null; installApk(f);
                        }
                    } catch (Exception e) {
                        updateDialogShown = false;
                        toast("بازکردن تنظیمات اجازه نصب ممکن نشد.");
                    }
                })
                .setNegativeButton("فعلاً نه", (d, w) -> {
                    installPermissionDialogVisible = false;
                    pendingUpdateFile = null;
                    updateDialogShown = false;
                    toast("فایل بروزرسانی دریافت شد؛ هر زمان خواستی از بخش بررسی بروزرسانی ادامه بده.");
                })
                .setCancelable(false)
                .show();
    }
    private void installApk(File apk) {
        try{
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".fileprovider",apk);
            Intent i=new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setDataAndType(uri,"application/vnd.android.package-archive");
            i.putExtra(Intent.EXTRA_RETURN_RESULT,true);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            installingUpdate = true;
            startActivityForResult(i, REQUEST_APK_INSTALL);
            recordTelemetry("install_opened",BuildConfig.VERSION_CODE,0,null);
        }catch(Exception e){installingUpdate=false;updateDialogShown=false;toast("بازکردن نصب‌کننده اندروید ناموفق بود.");}
    }
    private void recordTelemetry(String event,int from,int to,String diagnostic) {
        runIo(()->{
            try{
                JSONObject o=new JSONObject();o.put("installation_id",installId);o.put("app_version_code",BuildConfig.VERSION_CODE);
                o.put("app_version_name",BuildConfig.VERSION_NAME);o.put("android_sdk",Build.VERSION.SDK_INT);
                o.put("channel",prefs.getBoolean("beta_channel",false)?"beta":"stable");
                if(event!=null&&!event.isEmpty()){o.put("event_type",event);o.put("from_version_code",from);o.put("to_version_code",to);}
                if(diagnostic!=null){JSONObject d=new JSONObject();d.put("error_code",diagnostic);d.put("message","خطای عمومی بروزرسانی");o.put("diagnostic",d);}
                postJson(TELEMETRY_FUNCTION,o);
            }catch(Exception ignored){}
        });
    }
    private JSONArray requestJsonArray(String address) throws Exception {
        return api.getArray(address);
    }
    private String randomHex(int bytes) {
        byte[] b=new byte[bytes];new SecureRandom().nextBytes(b);StringBuilder s=new StringBuilder();
        for(byte v:b)s.append(String.format(Locale.US,"%02x",v));return s.toString();
    }
}